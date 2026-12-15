# LetMeSleep MVP 技术架构

本架构以尽快交付为目标：首版使用单 Android 应用、单进程、清晰 package 分层。暂不拆分多个 Gradle module，避免架构成本超过产品验证收益。

## 1. 推荐技术栈

- Kotlin
- Jetpack Compose + Material 3
- Coroutines / Flow / ViewModel
- Room + DataStore
- OkHttp + Kotlinx Serialization
- Hilt（若引入DI成本过高，可先使用轻量手动DI）
- AndroidX Navigation Compose
- JUnit + kotlinx-coroutines-test + Android instrumentation tests

依赖版本由 Agent 在创建工程时选用兼容的稳定版本并锁定。JDK与Android Gradle Plugin按实际SDK工具链要求选择。minSdk暂定26。

## 2. 逻辑分层

```text
app/
  MainActivity / Application / navigation / DI
  data/
    db/             Room entities, dao, migrations
    notification/   NotificationListenerService, parsers
    ai/             OpenAI-compatible provider, schema validation
    alarm/          AlarmManager, BroadcastReceiver, ringing
    dnd/            app-owned AutomaticZenRule
    repository/     repository implementations
  domain/
    model/          Session, Message, Conversation, Event, WakePlan
    policy/         source rule resolution
    analysis/       AI request/response and event update
    scheduling/     pure Kotlin deadline/wake calculation
    session/        rest session state machine
  feature/
    home/
    inbox/
    policy/
    report/
    settings/
  ui/
    theme/          typography, colors, reusable components
```

依赖方向：UI → domain use cases/interfaces ← data/platform implementations。业务算法不能依赖 Android framework。平台能力通过接口注入，便于Fake测试。

## 3. 核心组件接口建议

```kotlin
interface NotificationIngestor {
    suspend fun ingest(snapshot: NotificationSnapshot)
}

interface NotificationParser {
    fun parse(snapshot: NotificationSnapshot): ParsedNotification
}

interface AiProvider {
    suspend fun analyze(request: EventAnalysisRequest): EventAnalysisResult
}

interface PolicyResolver {
    fun resolve(source: MessageSource, mode: RestMode): ResolvedPolicy
}

interface WakeScheduler {
    suspend fun schedule(plan: WakePlan): ScheduleResult
    suspend fun cancel(planId: String): ScheduleResult
    suspend fun reconcile(sessionId: String)
}

interface DndController {
    suspend fun enableOwnRule(sessionId: String): DndResult
    suspend fun disableOwnRule(sessionId: String): DndResult
    suspend fun inspect(): DndCapability
}
```

具体接口允许 Agent 根据实际代码调整，但必须保持可测试、职责单一，不得让 Composable 直接操作 AlarmManager 或 NotificationManager。

## 4. 通知处理流水线

1. `NotificationListenerService` 收到回调。
2. 只快照允许字段：package、postTime、notificationKey、title、text、MessagingStyle可用消息、conversation title、Person等。
3. 过滤本应用通知、非选中应用、重复系统回调和不相关进度通知。
4. 交由微信/QQ parser；无法解析时使用 GenericParser。
5. 解析出 app、conversation、sender、contentVisibility、receivedAt及置信度。
6. Room事务写入 Notification + Message + AnalysisQueue。
7. PolicyResolver匹配规则。
8. 本地快速规则识别硬规则和明显紧急情况；其余调用AI。
9. AI结果经过Schema、证据、revision、时间合理性校验。
10. EventDecisionEngine计算是否唤醒与targetAt。
11. Room事务写入Decision + WakePlan + Outbox。
12. Outbox worker执行AlarmManager/DND等平台动作并回写结果。

NLS回调不允许执行网络请求。队列必须有上限和溢出记录，不能静默丢弃。重连补读active notifications只能尽力补偿，不能声称获得完整离线历史。

## 5. AI接口

首版实现一个OpenAI-compatible provider，配置字段：`baseUrl`、`model`、`apiKey`、`timeoutSeconds`。API Key使用Keystore保护。请求采用JSON schema约束；供应商不支持严格结构化输出时，本地仍需解析并校验，不得信任模型原始输出。

`docs/decision.schema.json` 是第一版响应契约。客户端还要校验：

- requestId/sessionId/eventId/revision必须与请求一致。
- estimatedDurationMinutes.min <= max。
- evidenceIds必须来自当前请求提供的消息。
- deadlineEvidenceIds、resolutionEvidenceIds必须是evidenceIds子集。
- deadline非空时必须有对应证据。
- 取消/解决事件必须有可信证据，不能仅凭模糊措辞取消高风险事件。
- 所有时间必须含时区偏移或由明确zoneId解析。

## 6. 事件与调度一致性

同一事项由Event聚合多条Message证据。新消息到达时提升eventRevision。AI响应返回时如果revision已过期，直接丢弃并重新分析。任何已排闹钟在触发时重新读数据库核验revision与状态。

数据库和AlarmManager不具备跨系统事务，使用Outbox：

- Room事务内保存新WakePlan和SCHEDULE操作。
- 执行器读取未完成Outbox并调用WakeScheduler。
- 成功后标记完成；失败保留错误并更新健康状态。
- 应用启动、设备重启、权限恢复时执行reconcile。

PendingIntent身份使用稳定唯一标识（例如唯一data URI），不要只依赖extras区分闹钟。

## 7. 权限与真实值守门槛

首页状态至少包含：

- Notification access：已授权/未授权/服务未连接。
- POST_NOTIFICATIONS：已授权/未授权。
- Exact alarm：可用/不可用。
- Full-screen intent：可用/不可用/不适用。
- DND policy access：已授权/未授权。
- App-owned DND rule：已启用/未启用/异常。
- AI provider：已连接/未配置/错误。
- Last captured notification：时间戳。
- Overall health：HEALTHY/DEGRADED/UNKNOWN。

缺少关键能力时只允许Shadow Session。真实值守开始前验证可用性，结束时撤销本应用创建的规则和计划。Android版本和厂商ROM会影响行为，不能仅凭API返回值推断声音一定会播放。

## 8. 首版数据表

- `RestSession`: mode, startAt, plannedEndAt, state, policySnapshot, health。
- `NotificationRecord`: packageName, notificationKey, postedAt, visibility, parserVersion。
- `Message`: conversationId, senderId, contentEncrypted, receivedAt, fingerprint。
- `Conversation`: app, type, displayName, identityConfidence。
- `SenderAlias`: conversationId, senderKey, displayName, userConfirmed。
- `SourcePolicy`: scopeType, scopeId, mode, strategy, enabled, updatedAt。
- `Event`: status, risk, urgency, deadline, revision, requiresUser。
- `EventEvidence`: eventId, messageId, relationType。
- `DecisionLog`: requestId, model, outcome, reason, validationStatus, action。
- `WakePlan`: eventId, revision, targetAt, state, alarmIdentity。
- `OutboxOperation`: operation, payload, state, attempts。
- `CoverageGap`: startAt, endAt, cause, severity。

不要为了第一版加入复杂的跨账号身份图谱或云端同步字段。

## 9. 测试重点

纯Kotlin单测：策略继承、未知身份、deadline计算、跨午夜、自然醒、正常结束提醒比较、事件更新/取消、旧revision丢弃、超时兜底。

Android测试：NLS服务连接、Room迁移、AlarmManager计划/取消、重启恢复、DND自有规则创建/删除、响铃页面、通知渠道、权限撤销。

真机测试：微信和QQ不同版本通知格式、群聊/私聊、同一群不同发信人、合并通知、折叠通知、锁屏、Doze、静音/勿扰叠加、目标国产ROM后台限制。
