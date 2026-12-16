# 熄屏闹钟排查 · 2026-12-16

- vivo V2309A 将前台优先级测试广播标记为 DEFERRED，延迟 32.24 秒，ADB 亮屏后才响铃，用户已停止。
- 测试及正式闹钟改用 getForegroundService 直接启动 AlarmDispatchService，正式计划沿用原有效性检查。查看闹钟只进入首页。
- assembleDebug、testDebugUnitTest 通过，46 项单测。01:23:34 覆盖安装，本机与手机 APK 哈希一致。
- 01:27:41 用户测试失败，系统允许启动服务但亮屏后仍 app=null、startForegroundCount=0，无补响。
- 01:31:14 已覆盖安装短时预启动版，哈希核对一致，assembleDebug 和 testDebugUnitTest 通过。仅设定时剩余 30 秒内的计划预启动服务并短暂持有 CPU 锁，单次上限 35 秒。
- 01:35 第三版 10 秒测试失败。26.506 调度服务已前台，27.763 熄屏，33.620 CPU 锁被释放，33.635 系统记录 fast_freezer 冻结应用，36.470 闹钟到点。01:36:09 ADB 亮屏后服务停止，未见播放。前两轮也出现同类冻结。
- 01:39 同版复测时 vivo 已选中「允许后台耗电」。普通 10 秒闹钟通过一次：04.821 熄屏，13.530 系统触发，13.563 响铃服务启动，13.567 自动亮屏，13.675 创建响铃页。音频 USAGE_ALARM 为 started、未静音，调用 UID 10015。未调整自启动或关联启动。
- 14.915 服务停止后 14.964 响铃页再次创建，18.295 退出，未见服务重启。后续排查重复弹页，另验超过 30 秒、整夜和真实勿扰场景。
- 01:45 更新恢复版已安装，构建和 46 项单测通过。未打开应用，系统通过通知监听绑定启动进程 18746，收到 MY_PACKAGE_REPLACED，日志确认已请求重连并转为 CONNECTED。未验证设备重启、活动计划重排或 vivo 关联启动策略。
- 02:38 完成 P0 收尾（`AlarmRingingService.isRinging` 防停止后重复弹页）与 P1-P4 全套功能（多事件识别、介入窗口与策略预览、唤醒晚于起床自动取消转无提醒待办、简报按会话查询、多轮模拟器、连续催促升级、等待特定消息、唤醒反馈与统计、睡前确认卡、敏感信息脱敏、来源级云端 AI 开关、仅休息采集、锁屏隐藏详情、AI 至多 3 次指数退避重试）。`assembleDebug`、`testDebugUnitTest`（15 套件 60 项全通过）与 `lintDebug` 均通过并已安装至真机。

---

# 核心可靠性与智能值守完善 · 2026-12-16 深夜无声开发阶段

## 已完成内容
1. **Room 数据库 v1 → v2 非破坏性迁移**（`LetMeSleepDatabase.kt`, `Entities.kt`, `Daos.kt`, `schemas/.../2.json`）：
   - 新增 `analysis_tasks`（可恢复分析任务队列表）与 `alarm_execution_records`（闹钟执行全链路记录表）。
   - 为 `rest_sessions`、`events`、`decision_logs` 增量加列，补充全部高频查询索引并编写 `MIGRATION_1_2`。
2. **P0-1 真实值守准入机制**（`HealthModels.kt`, `GuardReadinessEvaluator.kt`, `PermissionDiagnostics.kt`, `AlarmChannels.kt`, `AppSettingsRepository.kt`, `RestSessionManager.kt`, `DiagnosticsScreen.kt`, `HomeScreen.kt`）：
   - 区分 `UNKNOWN` / `READY` / `VERIFIED` / `DEGRADED` / `UNAVAILABLE`；将 `lockscreenAlarmVerifiedAtMillis`、`dndAlarmVerifiedAtMillis`、渠道 `canBypassDnd()`、全屏提醒与能力指纹一致性统一纳入业务层 `RestSessionManager.startSession` 准入校验。
   - 权限撤销或渠道变更自动使旧核验失效；未核验时仍允许影子模式；AI 未配置不禁用普通结束闹钟与本地规则。
3. **P0-2 长时间熄屏值守可靠性**（`AlarmDispatchService.kt`, `AlarmRingingService.kt`, `AlarmTriggerReceiver.kt`, `WakeSchedulerImpl.kt`, `TestAlarmController.kt`, `OutboxProcessor.kt`, `RestSessionManager.kt`, `RingingActivity.kt`）：
   - 长时（>30s）触发路径申请有界 15s `PARTIAL_WAKE_LOCK`；取消时完整清理 `AlarmManager`、`PendingIntent` 与 `PREPARE`；`AlarmRingingService.stop` 同步置位 `isRinging=false` 与 `lastStoppedToken` 且 `RingingActivity.onCreate`/`onNewIntent` 双重防重弹；`claimPlanForFiring` 原子抢占 + `handleWakeAction` 同 `eventId+revision` 幂等；启动/系统变更清理遗留 `FIRING` 并在精确闹钟被撤销时自动降级退勿扰。
4. **P0-3 AI 过期响应与事件一致性**（`MessageAnalysisPipeline.kt`, `DecisionValidator.kt`, `EventAggregationEngine.kt`）：
   - 事务化重新核对会话状态、消息存在性、最新策略（含等待期间改 `NEVER_WAKE`）、候选 `matchedEventId` 范围、事件未被删除（移除旧快照回退防复活）且未关闭/升版；增加高风险事件模糊取消保护。
5. **P0-4 消息分析队列可靠性**（`MessageAnalysisDispatcher.kt`, `NotificationIngestorImpl.kt`, `LetMeSleepApp.kt`）：
   - 采集落库同步创建 `AnalysisTaskEntity`；队列支持持久化恢复（`recoverPendingTasks` 跳过/过期已结束会话）、有界并发与容量、同会话有序、硬规则快速通道绕过聚合/并发限制、显式异常记录与超限写缺口。
6. **P1-1 ~ P1-5 与性能优化**：
   - 首页可展开「值守实况中心」（真实 Flow 数据、0 条明确提示非链路正常）；
   - `AlarmExecutionTracker` 四状态追踪 + 简报执行记录展示 + `DiagnosticReportExporter` 本地脱敏诊断报告导出；
   - 三档隐私等级（标准/严格匿名化/仅本地）、全字段脱敏与真实上传预览、睡前交代仅本次有效/常用交代/简报命中高亮、OpenAI `usage` token 解析 + 群聊 3 秒聚合 + 单次会话 AI 预算上限；
   - 消除 `HomeScreen` / `RingingActivity` 1 秒全页重组、`LocalCipher` 缓存 `SecretKey`、加解密移至 `Dispatchers.IO`、`NotificationIngestorImpl` 解密缓存与 `AppIconImage` `LruCache(64)`。

## 当前验证状态（2026-12-16 早期无声基线，历史存档）
- `testDebugUnitTest`：**18 套件 82 项测试全部通过**（0 失败，0 跳过）（早期基线；随后误唤醒修复增至 83 项，本轮更新至 25 套件 130 项）。
- `assembleDebug`：早期构建 APK SHA-256 = `5027918421CAA83964303694B8905935BF6EE153E9D401229F4EFB1F7D162234`（已由后续构建替换）。
- `lintDebug`：0 错误，84 警告（早期基线；本轮最新为 0 错误，87 警告）。
- 真机验证：当时受深夜静音限制未安装测试；最新真机验收状态见 `docs/qa/DEVICE_TEST_CHECKLIST.md`（统一使用 `PASS` / `PARTIAL` / `FAIL` / `BLOCKED` / `NOT EXECUTED`）。

---

# 白天真机复测与误唤醒优化 · 2026-12-16 13:25

1. **历史基线说明（昨晚 8 小时实测 2 例误唤醒优化，83 项基线）**：曾针对过往 8 小时使用记录中的 2 例误唤醒优化 `UiFormatters.formatUrgencyLabel`、`OpenAiCompatibleAiProvider` 提示词、`WakeTimeCalculator` 与 `BriefingScreen`，该阶段 `testDebugUnitTest` 为 **18 套件 83 项全通过**，APK SHA-256 = `108E8C4D92BA749CA04C525CAD31D39D9722A6C025B8D158DF553DDA72AF9FF4`。该 8 小时使用记录与正式「8 小时连续可靠性测试（`#19`，`NOT EXECUTED`）」区分记录。
2. **此前真机安装与 v1→v2 迁移记录**：曾通过 `adb install -r` 安装至 vivo V2309A (`10AE461CPJ0062Y`)，完成 Room v1→v2 非破坏性迁移（`PRAGMA user_version=2`）；当前工程已进一步升级至 Room `v3`（非破坏性 `MIGRATION_2_3`），待新一轮真机安装验收（`#16b` `NOT EXECUTED`）。
3. **此前真机实测与当前复测状态对照**（详见 `docs/qa/DEVICE_TEST_CHECKLIST.md`）：
   - **#16a 应用更新后监听恢复**：`PASS`（NLS `user 0` 实时在线，渠道 `mImportance=4, mBypassDnd=true`）；**#16b Room v2→v3 迁移与活动会话闹钟恢复**：`NOT EXECUTED`。
   - **#1 / #2 锁屏与 5 分钟以上熄屏响铃**：`PARTIAL`（此前 60s 普通测试仅验证到 `SESSION_END` 路径与无残留服务；真实 DND 穿透、全屏 UI、5m/30m 深度熄屏与最新 `v3` 构建仍待复测）。
   - **#5 ~ #8 微信/QQ 四类消息与常规提醒**：`PARTIAL`（曾验证常规提醒输出 `IGNORE_TO_SUMMARY | VALID`；紧急联系、改期/取消及最新反漏报逻辑待真机复测）。

---

# 核心可靠性修复、睡前检查、持续事项与误唤醒优化（本轮无声本地开发）

## 已完成内容
- **P0-1 响铃播放与嵌套 Result 修复**：新增 `AlarmAudioBackend` / `DefaultAlarmAudioBackend` / `AlarmToneHandle` / `AlarmPlaybackCoordinator.startPlayback`，消除 `AlarmRingingService` 与 `AlarmTriggerReceiver` 对 `startAlarmSound()` 的双重 `Result` 包装误报；严格区分 `_isVibrating` 与 `_isPlaying`（仅可观测音频启动后置真），并脱敏记录失败原因。
- **P0-2 持久化分析队列防积压**：`MessageAnalysisDispatcher` 改由 Room `analysis_tasks` 驱动持续补水（`drainPendingTasks`、`scheduleRetryDrain`、`claimPendingTask` 原子领取），新增独立高优先级快车道避免 `ALWAYS_WAKE`/`NEVER_WAKE` 被积压 AI 请求阻塞，支持恢复保护运行中任务、会话结束/清理过期任务及队列积压提示。
- **P0-3 群聊消息聚合竞态修复**：使用 `(createdAtMillis, messageId)` 确定性排序、限制 `(sessionId, conversationId)` 范围、保留完整 `mergedMessageIds` 作为 `EventEvidenceEntity`、引入 `maxGroupWaitMillis` 上限与批量失败回滚；新增 `ContextWindowBuilder` 保留活跃事件锚点证据（12 条 / 3000 字符上限），防止连续刷屏挤掉早期关键事项。
- **P0-4 闹钟执行记录并发一致性**：`AlarmExecutionTracker` 引入 `Mutex` + `database?.withTransaction` 与唯一索引 `(planId, revision)`（`id="$planId:$revision"`），保留调度/触发/启动/音频请求/可观测音频/界面展示/用户停止时间戳，阻止迟到回调覆盖终态或把音频失败覆盖为成功，记录内容经 `SensitiveTextRedactor` 脱敏。
- **P0-5 误唤醒与高风险漏报平衡**：调整 `UrgencyConsistencyGuard`、`WakeTimeCalculator`、`LocalFallbackAnalyzer`、`EventAggregationEngine` 与 `LocalChineseDeadlineParser`，防止 `CAN_WAIT` 误压制明确紧急信号，同时避免常规课前叮嘱/无截止提醒在自然醒模式下误早叫，补充 13+ 类合成场景回归测试。
- **P1-1 睡前检查 & P1-2 跨会话持续关注**：新增 `PreSleepCheckRepository` 与首页「睡前检查」入口及弹窗（支持最近 1 小时/3 小时/今天/上次休息结束以来，遵守 `captureOnlyDuringRest` 与本地优先隐私边界，确认前不创建实际闹钟）；新增 `PersistentFollowUpEntity` / `PersistentFollowUpDao` 与 Room `v2→v3` 非破坏性迁移（`MIGRATION_2_3` + `3.json`）。
- **P1-3 作息日程背景 & P1-4 误唤醒反馈细化**：扩展 `UserProfileContext` 结构化作息与 `ScheduleContextBuilder`（48h 最小摘要，防准备与通勤时长重复扣减）；`GuardFeedbackRepository` 支持 10 类细化反馈原因，新增 `FeedbackRuleSuggestionEngine`（可预览/采纳/拒绝/撤销，禁止静默自动修改）。
- **P2-1 ~ P2-3 与 UI 精简**：新增隔离环境 `HistoricalSessionReplayer`（注入 `FakeClock`，不写库不调真实闹钟/DND）、`GuardHealthReportBuilder`、`AiQualityDashboardCalculator` 与可选用户自配 Token 单价；首页/简报/设置页补充对应入口并精简冗余灰字副标题。

## 当前验证状态（本地单测 + 白天授权真机部分验收）
- `testDebugUnitTest`：**25 套件 130 项测试全部通过**（0 失败，0 跳过）。
- `assembleDebug`：构建成功，`app/build/outputs/apk/debug/app-debug.apk` SHA-256 = `E5C090FA8021CAD9BB374A042A6D629A23C617FE6EFE0751C82D7303451F3C46`（已通过 `adb -P 5055 -s 10AE461CPJ0062Y install -r` 安装，设备端 `sha256sum` 完全一致）。
- `lintDebug`：**0 错误，87 警告**（主要为既有 `GradleDependency` 54 与 `UseKtx` 18 等，无新增 error）。
- **白天授权真机实测结果（2026-12-16 17:34–17:53，vivo V2309A `10AE461CPJ0062Y`）**：
  - **#16a（`PASS`）**：Room `v2→v3` 非破坏性迁移成功（`PRAGMA user_version=3`，既有表记录完整保留并新增 `persistent_followups` 与 `(planId, revision)` 唯一索引），NLS `user 0` 在线。
  - **#1 / #4 探针（`PARTIAL`）**：「10秒后测试闹钟 + 立即熄屏」与「真实勿扰下10秒响铃测试 + 立即熄屏」均成功触发 `Dozing -> Awake`、锁屏弹出 `RingingActivity`、`USAGE_ALARM` 播放与 `GAIN_TRANSIENT_EXCLUSIVE` 焦点，滑动停止后 `AlarmRingingService` 无残留；附带观察到若仅划掉 `RingingActivity` 未点击诊断页「停止/取消」，`probe-test` 规则仍保持激活直到点击「停止/取消」（待评估改进）。独立 60s 非勿扰、5m/30m 熄屏与 60m 真实勿扰尚未执行。
  - **#14（`PASS`）**：`NAP|REAL|ACTIVE` 会话（`e392df96`）期间强杀进程（`PID 23717 -> 7925`），`17:47:34` 自动重排 `TRIGGER_WAKE_PLAN`，会话与 `WakePlan` / `alarm_execution_records` 无重复、无丢失。
  - **#16b（`PASS`）**：同一活动会话期间执行 `adb install -r`（`PID 8901`），`17:48:05` 自动重排 `TRIGGER_WAKE_PLAN` 至 `18:16:37`，`ZenRule` 保持 `STATE_TRUE`，NLS 重连 `user 0`，无重复触发。
  - **#17（`PASS`）**：`REAL|ACTIVE` 会话（`00d430a2`）期间执行 `disallow_listener`，`mZenMode` 立即由 `ZEN_MODE_IMPORTANT_INTERRUPTIONS` 退出为 `ZEN_MODE_OFF`，会话转 `DEGRADED`，`coverage_gaps` 写入断开记录并触发人工核验失效保护（已恢复监听权限并重新完成人工确认，设备已回退至健康待机与 `ZEN_MODE_OFF`）。
  - **#20 / #21（`PARTIAL`）**：手动结束 `e392df96` 后 `mZenMode=ZEN_MODE_OFF`、`wake_plans=CANCELLED`、`alarm_execution_records=CANCELLED|计划已取消`；睡前检查（正确提示「仅休息期间采集通知」且零闹钟调度）、持续关注写入（测试后已清空）、值守健康报告展开与历史会话回放（12 项事件，`ZEN_MODE_OFF` 与零新建闹钟）已真机验证；「加入本次值守」入会话与分析中全清数据仍待测。

## 后续真机待补测项
> 1. 需真实发送新微信/QQ 样本验证 `v3` 在线分流、多事件并存、改期取消、断网/429 退避与满队列快车道（`#9`–`#13`）。
> 2. 需完成 60s / 5m / 30m 完整定时响铃、60m 真实勿扰、手机重启（`#15`）、低电量（`#18`）与正式整夜 8 小时稳定性测试（`#19`）。
> 3. 建议后续评估改进：仅划掉 `RingingActivity` 时是否同步关闭 `probe-test` 临时勿扰规则，避免用户未点诊断页「停止/取消」时留在测试勿扰状态。
