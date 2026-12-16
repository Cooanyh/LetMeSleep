# 05 数据库、迁移、设置持久化与数据生命周期审查

## 审查范围

- `data/db/Entities.kt`、`Daos.kt`、`LetMeSleepDatabase.kt`、`app/schemas/**/1.json`–`4.json`
- `data/settings/AppSettingsRepository.kt`、`data/security/LocalCipher.kt`、`DataRetentionManager.kt`
- `data/session/PreSleepCheckRepository.kt`、`AppContainer.kt`、`LetMeSleepApp.kt`
- `DatabaseMigrationContractTest.kt` 及设置页清理/保存调用链

## 发现

### PER-01【P1】全新安装默认在非休息时段也采集并持久化通知正文

- **证据**：`data/settings/AppSettingsRepository.kt:49,99`；`data/notification/NotificationIngestorImpl.kt:100-103,151-164`
- **触发与影响**：默认 `captureOnlyDuringRest=false`，无活动会话时仍写入消息、会话、发信人、通知记录与分析任务。`docs/PRODUCT_SPEC.md:225` 要求“默认仅在休息会话内保存正文”，当前默认行为与隐私承诺相反。
- **建议**：默认值改为 `true`（历史持久化值按用户显式选择迁移）；没有活动会话时不落正文，或只在用户明确授权后采集。
- **置信度**：高，静态确认。

### PER-02【P1】已确认会话按 `displayName` 回退匹配，同名不同会话消息/策略串线

- **证据**：`data/db/Daos.kt:89-90`；`NotificationIngestorImpl.kt:117-118`；`feature/inbox/InboxScreen.kt:308-312`
- **触发与影响**：一个会话校准为 `CONFIRMED` 后，同 app 下另一不同 `conversationKey` 但同名的会话会命中 `findConfirmedConversationByLabel`，消息落入旧 `conversationId`，上下文、规则和发信人别名跨会话混用。与 `01-notification-capture-privacy.md` 的 CAP-07 为同一缺陷。
- **建议**：仅按 `(app, conversationKey)` 匹配，删除 label fallback；类型校准不改变稳定会话键或显式迁移。
- **置信度**：高，静态确认。

### PER-03【P1】“清空全部本地业务数据”遗漏内容型表，清空后事件标题/理由/睡前交代仍保留

- **证据**：`feature/settings/SettingsPrivacyAndSimSubpages.kt:152-188,336-343`；`Daos.kt:161-179`；`Entities.kt:12-33,207-234`
- **触发与影响**：清空只覆盖消息/记录/会话/发送者/任务/缺口/事件/证据/决策/简报，可选的持续关注默认不清；`wake_plans`（标题、原因）、`outbox_operations`、`alarm_execution_records`、`rest_sessions`（明文 `watchIntentSnapshot`、策略快照）继续保留。活动会话的 DND、结束闹钟仍生效，旧计划的 `eventId` 唤醒计划即使之后被取消，用户也已看到“全部清空”。与 CAP-03、SET-06 为同一缺陷。
- **建议**：统一清理服务/事务覆盖全部业务表及 DataStore 自由文本；先确认并结束活动会话、取消 AlarmManager 计划、停响铃和自有 DND；规则/设置保留名单在 UI 明示。
- **置信度**：高，静态确认。

### PER-04【P2】自动保留永久遗漏 `wake_plans`、`outbox_operations`、`persistent_followups` 及部分会话

- **证据**：`DataRetentionManager.kt:11-27`；`Daos.kt:438-445`；`Entities.kt:217-218,319-331`
- **触发与影响**：超摘要保留期后 events/decisions 会被删，但含 `title/reason/summary/conversationLabel` 的 wake_plans、终态/过期 `persistent_followups` 与 outbox_operations 永久留存；`rest_sessions` 只删 COMPLETED/FAILED，遗留 DEGRADED/RECOVERING 会话及其 watchIntentSnapshot 不清理；整个清理无事务，部分失败会留下不一致状态。自动清理还缺周期触发（见 CAP-06）。
- **建议**：为三表增加按时间/终态清理的 DAO，把整批清理放入 `withTransaction`，并对异常状态会话设保留上限；设置页显示清理范围与上次时间。
- **置信度**：高，静态确认。

### PER-05【P2】通知落库跨 5 次独立写入且无事务，异常/冲突留下孤儿或不可分析数据

- **证据**：`NotificationIngestorImpl.kt:105-115,117-130,132-146,148-164,165-177,180`；`docs/ARCHITECTURE.md` 第 4 节
- **触发与影响**：记录、会话、发信人、消息、分析任务各自写入；中途崩溃或唯一约束冲突时（插入返回值被忽略）可能“消息已落库但无分析任务永不分析”，或用新 UUID 继续写入导致父子关系缺失。重试还可能新增重复通知记录。架构要求的 Room 事务未落实。
- **建议**：`@Transaction` DAO 一次完成整条入库；插入冲突后读取实际 ID；去重检查与插入放同一事务。
- **置信度**：高，静态确认。

### PER-06【P2】清空已捕获消息不排空/隔离在途通知队列，旧通知清空后重新写回

- **证据**：`NotificationIngestorImpl.kt:55-66,82,240-246`
- **触发与影响**：清空时 Channel 中已入队快照与在途 `processSnapshot` 未取消/等待/隔离，返回后旧快照继续落库，被清除的通知重新出现。与 CAP-05 同源。
- **建议**：清理 epoch/mutex，drain 队列并等待/隔离在途处理后再删库。
- **置信度**：高，静态并发确认。

### PER-07【P2】`LocalCipher` 吞掉加密异常返回空串，缺密钥失效检测/轮换恢复

- **证据**：`LocalCipher.kt:25-39,41-55,58-83`；调用链 `NotificationIngestorImpl.kt:149`、`data/briefing/BriefingRepository.kt:115-141,320-329`、`SettingsConnectionSubpages.kt:512-520`
- **触发与影响**：Keystore 异常时消息以空密文落库、API Key 保存为空串仍提示成功（或覆盖旧 Key）、简报空密文无法解码且占用 session 阻止再生成。密钥丢失/失效后同别名自动生成新钥，旧密文永久不可解，没有告警或迁移路径。
- **建议**：加密失败抛错/返回 `Result`，禁止空串保存；密文带 key 版本并检测不可解密数据，提供显式重建与清理。与 CAP-11 为同一缺陷的扩展。
- **置信度**：高，密钥实际失效为静态推断。

### PER-08【P2】未关联事件的本地消息可反复“持续关注”，生成重复 follow-up、事件和闹钟

- **证据**：`data/session/PreSleepCheckRepository.kt:276-281,138-142,403-433,437-473,569-574`；`feature/home/PreSleepCheckSheet.kt:340-391`
- **触发与影响**：`MESSAGE` 项无 eventId/followUpId，首次“加入持续关注”生成 `sourceEventId=null` 的新行；reload 后原消息项仍显示按钮可再次插入。两项同时被带入会话时会生成不同 `session:<id>:fu:<id>` 事件并各自调度，重复唤醒风险。
- **建议**：增加稳定的 `sourceMessageId/itemKey` 唯一键并按它 upsert；把已被 follow-up 覆盖的消息纳入 covered 集合，不再显示原消息项。
- **置信度**：高，静态确认。

### PER-09【P2】云端 AI 发送许可未绑定 Base URL，切换接口后沿用旧授权

- **证据**：`SettingsConnectionSubpages.kt:264-272,393-400,508-521`；`AppSettingsRepository.kt:123-138`
- **触发与影响**：`aiCloudConsentGranted=true` 时修改 Base URL 并保存，旧布尔授权保持 true，新服务地址立即收到后续通知上下文，未对新目的地重新确认；与 UI 展示的“已授权发送范围/地址”脱节。
- **建议**：把授权绑定规范化 endpoint/主机摘要，Base URL 变化自动撤销云授权并要求重新确认；测试与预览同步使用已授权地址。
- **置信度**：高，静态确认。

### PER-10【P3】迁移测试未真正执行 v1→v4，仅检查 JSON 列名和源码关键字

- **证据**：`app/src/test/java/com/letmesleep/app/data/db/DatabaseMigrationContractTest.kt:28-40,43-84,87-103`；无 `app/src/androidTest`，无 `MigrationTestHelper`
- **触发与影响**：迁移 SQL 的类型、NOT NULL、索引、去重错误只要 JSON 列名和源码关键字存在就能通过；老用户升级时 Room schema 校验崩溃或数据错误无法提前暴露。内存模拟（本次子智能体辅助核对）显示当前三段 SQL 的表/列/类型/主键/索引/外键与 `4.json` 一致、`integrity_check=ok`，但这不替代正式迁移测试，也未验证 Room 2.7.1 实际旧数据行为。
- **建议**：增加 instrumented `MigrationTestHelper` 或 Robolectric SQLite 测试，真实执行 v1/v2/v3→v4，写入重复 `(planId,revision)`、旧会话/旧事件等数据并断言保留与唯一约束；当前 UI 报告将其列为 P2 测试缺口。
- **置信度**：高，静态确认。

### PER-11【P3】BriefingRepository 收藏/已读是非事务 read-modify-write，并发点击会覆盖整行状态

- **证据**：`data/briefing/BriefingRepository.kt:163-187,189-211`；`Daos.kt:534-535`（REPLACE）
- **触发与影响**：快速双击收藏或“已读”与“收藏”并发，两个协程各读旧行再整行写回，后写者可能把 `isHandled/isBookmarked` 回退为 false。
- **建议**：使用原子单字段 UPDATE，或 `@Transaction`/按 `(sessionId, articleId)` 的互斥串行化后写入。
- **置信度**：中高，静态并发推断。

## 已核对项与验证边界

- 当前 `MIGRATION_1_2/2_3/3_4` 未发现确定性结构错误；内存 SQLite 重放仅见 `DEFAULT` 字面量差异（实体默认值与 DDL 默认值不同），未观察到破坏性操作。正式结论仍需真实迁移测试。
- 未确认到缺索引型确定性性能瓶颈；未发现敏感字段直接写入日志。
- AppContainer 单例初看无生命周期越界；所有结论为静态审查，未实际执行迁移或并发复现。
