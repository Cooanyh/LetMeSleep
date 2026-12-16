# 01 通知采集、解析、隐私与安全审查

## 审查范围

- `app/src/main/java/com/letmesleep/app/data/notification/**`
- `data/security/**`、`domain/security/**`、`data/diagnostics/**`、`data/feedback/**`
- `data/session/PreSleepCheckRepository.kt`（采集隐私相关部分）
- `AndroidManifest.xml`、`res/xml/backup_rules.xml`、`res/xml/data_extraction_rules.xml`
- 相关单测与设置/消息页调用入口

## 发现

### CAP-01【P1】正文关键词被当作“小程序/公众号”分类依据，导致会话键漂移与规则失效

- **证据**：`app/src/main/java/com/letmesleep/app/data/notification/parser/NotificationParser.kt:41-46,80-82,97-99,120-125,154-159,218-221,258-263`
- **触发与影响**：好友私聊或群聊正文只要出现“小程序”“服务通知”“微信支付”“公众号”“订阅号”“腾讯新闻”“QQ看点”“QQ邮箱提醒”等词，就会被判为 `MINI_PROGRAM`/`OFFICIAL_ACCOUNT`。会话键随之变为 `wechat:MINI_PROGRAM:...` 等，发信人被改写为会话标题，原会话级规则（含 `NEVER_WAKE`/`ALWAYS_WAKE`）不再命中，并可能新建同名会话、破坏 AI 上下文与唤醒判断。
- **建议**：标记词只匹配标题或明确的官方通知模板，不要检索任意正文；补充私聊/群聊正文包含这些关键词的回归样本。
- **置信度**：高，静态确认。

### CAP-02【P1】私聊正文含“短前缀: 内容”被误判成群聊，并错误拆分发信人

- **证据**：`app/src/main/java/com/letmesleep/app/data/notification/parser/NotificationParser.kt:48-53,73-79,174-179,211-217,348-369`
- **触发与影响**：联系人私聊正文以“老师：明天交报告”“提醒：……”“Note: ……”开头时，`hasLikelySenderPrefix` 返回 true，`isGroup` 成立；结果变为 `GROUP`，冒号前文本被当成发信人并从正文截掉。会话键由 `PRIVATE` 变为 `GROUP`，会话规则失效，且发信人被错误归因，违反“不可见字段不得猜测”。
- **建议**：仅凭 `isGroupConversation`、`conversationTitle`、`MessagingStyle` 或明确系统群模板判群聊；单凭冒号保持私聊，发信人标为未知；补含冒号私聊样本。
- **置信度**：高，静态确认。

### CAP-03【P1】“清空全部本地业务数据”和自动保留均遗漏多类通知衍生明文

- **证据**：`feature/settings/SettingsPrivacyAndSimSubpages.kt:180-188`；`NotificationIngestorImpl.kt:240-246`；`DataRetentionManager.kt:11-27`；`MessageAnalysisPipeline.kt:449-455`；`RestSessionManager.kt:278-290`；`OutboxProcessor.kt:30-44`；`Daos.kt:313-320`；`GuardFeedbackRepository.kt:63-67,82-93,112-117`；`PreSleepCheckRepository.kt:403-473`
- **触发与影响**：清空后仍保留：`rest_sessions.watchIntentSnapshot`（明文睡前交代）、`wake_plans.title/reason`（会话/联系人名、AI 事件标题与原因；取消只改状态）、`outbox_operations`、`alarm_execution_records`；`GuardFeedbackRepository` 的明文 `eventTitle/reasonNote` 写入 SharedPreferences（最多 300 条且无清空/过期）；`persistent_followups` 的明文 `title/summary` 无按龄清理；保留清理也不删除无消息的 `conversations`/`sender_aliases` 显示名。清空可能不停止活动会话、勿扰和旧闹钟计划。
- **建议**：建立统一的数据资产与清理清单，按“活动清理（先结束会话/取消闹钟/关 DND）+ 全表清理/过期”执行；对《留存计划》等衍生文本加密或只存最小字段；为清理完整性补测试。另见 `07-ui-settings-ringing.md` 与 `05-persistence-settings.md`。
- **置信度**：高，静态确认。

### CAP-04【P2】冷启动默认 `AppSettings()` 竞争窗口可绕过已关闭的监听/采集限制

- **证据**：`NotificationIngestorImpl.kt:57-58,73-80,100-103`；`AppSettingsRepository.kt:18-19,66-70`；`LetMeSleepNotificationListenerService.kt:41-49`
- **触发与影响**：进程冷启动后，DataStore 首次发射前 `currentSettings.value` 是默认值（微信/QQ 监听均 `true`、`captureOnlyDuringRest=false`）。此时到达的通知会被接收并可能以默认值持久化，即使用户已关闭微信/QQ 监听或开启“仅休息期间采集”。
- **建议**：初始值改为未加载状态；消费端等待真实设置首次值或重新 `settings.first()`；不把默认值当已授权配置使用。
- **置信度**：中高，静态时序推断，未真机复现。

### CAP-05【P2】清空操作与通知队列/在途处理不串行，已清空数据可能“复活”

- **证据**：`NotificationIngestorImpl.kt:55-65,82,90-180,240-246`；`SettingsPrivacyAndSimSubpages.kt:180-188`；`InboxScreen.kt:156-168`
- **触发与影响**：队列（容量 256）中待处理快照或在途 `processSnapshot` 不会随清空清空/等待/取消；清空完成后残留快照继续插入消息、会话、别名、任务，界面重新出现数据。单条入库跨多表写入且无事务，异常时可能半写入。
- **建议**：由同一串行 actor/互斥保护写入与清空，清空时丢弃旧队列、等待/取消在途任务并用代际号阻止旧快照落库；单条入库使用 Room 事务。
- **置信度**：高，静态确认。

### CAP-06【P2】自动保留策略没有周期触发

- **证据**：`LetMeSleepApp.kt:25-29`（仅 `onCreate` 一次）；`SettingsPrivacyAndSimSubpages.kt:323-331`（仅手动保存触发）；全仓仅这两处调用 `purgeExpiredData`
- **触发与影响**：通知监听服务使进程长期存活超过保留期时，不会自动执行清理；实际保留期可能远长于用户设置（可能到下次冷启动）。
- **建议**：增加可注入时钟的周期任务（WorkManager 或会话结束/开始钩子）执行清理并保留启动兜底。
- **置信度**：高，静态确认。

### CAP-07【P2】`CONFIRMED` 会话按 `displayName` 回退匹配，合并同名不同会话

- **证据**：`NotificationIngestorImpl.kt:117-130`；`Daos.kt:89-93`；`InboxScreen.kt:307-312`
- **触发与影响**：在消息页将会话 A 校准类型后写入 `confidence='CONFIRMED'`。之后出现同名但不同 `conversationKey`/类型的新会话 B（如联系人“张三”与群“张三”）时，`findConversation` 未命中，`findConfirmedConversationByLabel` 仅按 `app+displayName` 找到 A 并复用其 ID；B 的消息落入 A，触发 A 的会话规则、AI 屏蔽项并混合上下文。
- **建议**：禁止仅按显示名回退到不同 `conversationKey`；校准类型时显式保持原键或迁移并标记，不要合并新键；补同名异会话回归测试。
- **置信度**：高，静态确认。

### CAP-08【P2】去重指纹混入 2 秒时间桶，10 分钟窗口中既漏去重又误删真实消息

- **证据**：`NotificationParser.kt:99,237,286`；`NotificationIngestorImpl.kt:93-98,250`
- **触发与影响**：同一通知内容隔 >2 秒重新发布时时间桶变化，10 分钟窗口查不到，重复入库并重复分析；同一会话同一发信人在同一 2 秒桶连续发送相同短消息（如两次“好的”）则被当作重复丢弃。
- **建议**：拆分“同通知更新”与“新消息”的判重键；不只是用粗时间桶同时承担两种职责；补重复刷新与短时同文消息测试。
- **置信度**：高，静态确认（依赖应用重发行为）。

### CAP-09【P2】诊断采样实际保存并展示全文、关闭不清空，与界面声明不符

- **证据**：`LetMeSleepNotificationListenerService.kt:51-74`；`ListenerConnectionTracker.kt:30-43`；`DiagnosticsScreen.kt:495-515,545-555`
- **触发与影响**：开启“采样测试”后，完整 `title` 和正文写入内存并在诊断页按 `textPreview` 全文展示；界面说明却称仅保留“标题与可见性”。关闭开关不清空样本，验证码/银行/私聊全文一直留在内存到手动清空或进程结束。
- **建议**：仅采集必要字段或脱敏截断；修正说明；关闭/离开诊断页时自动清空。
- **置信度**：高，静态确认。

### CAP-10【P2】脱敏可被常见格式绕过；`STRICT` 模式正文中的联系人/群名仍上传

- **证据**：`domain/security/SensitiveTextRedactor.kt:10-13,23-34`；`OpenAiCompatibleAiProvider.kt:342-381`；对照 `OpenAiBriefingEditorialProvider.kt:188-213`；设置页说明 `SettingsPrivacyAndSimSubpages.kt:218,254-260`
- **触发与影响**：`138-0013-8000`、`138 0013 8000`、带空格银行卡号、URL 片段/路径内令牌不在现有正则覆盖内；`STRICT` 只匿名化会话名/发信人字段，正文里出现的真实姓名、群名仍原样外发，与简报编辑 provider 的替换策略不一致。
- **建议**：先归一化分隔符再匹配，补充 URL/令牌模式；`STRICT` 用同一匿名映射替换正文、事件、睡前交代和背景中的已知名称；补格式绕过与上传字段全集测试。
- **置信度**：高，静态确认。

### CAP-11【P3】`LocalCipher.encrypt` 失败静默返回空串，丢失正文或覆盖已有 API Key

- **证据**：`LocalCipher.kt:25-39`；`NotificationIngestorImpl.kt:148-164`；`SettingsConnectionSubpages.kt:512-521,538-547`；`AppSettingsRepository.kt:130-138`
- **触发与影响**：Keystore 异常被吞并返回 `""`。通知仍标 `FULL` 但密文为空，原文不可恢复；保存 AI 配置时空串作为非空参数覆盖原有可用 Key，且无错误提示。
- **建议**：加密返回 `Result<String>` 或可空；失败时中止写入并保留旧 Key；区分空明文与加密失败。
- **置信度**：高，依赖 Keystore 异常路径。

### CAP-12【P3】通知入库异常被静默吞掉且无覆盖缺口

- **证据**：`NotificationIngestorImpl.kt:61-65,106-180`
- **触发与影响**：Room/SQLite 异常被消费循环的 `runCatching` 吞掉，不记 `coverage_gaps`、不重试、不打脱敏日志，通知丢失且界面无降级提示；失败时还可能留下孤立记录/会话。
- **建议**：入库事务化；失败写覆盖缺口并按策略有限重试，日志只记录异常类名等非敏感信息。
- **置信度**：高，静态确认。

## 已核对未发现明显问题的点

- 未发现通知正文或 API Key 被直接写入 `Log`、`println`、`printStackTrace`；闹钟/分析日志基本只记状态或异常类名。
- 未发现通知正文直接构造 Intent/URL、WebView 加载或命令执行。
- `allowBackup="false"`，备份/迁移规则排除了数据库、SharedPreferences、DataStore；NLS 服务受 `BIND_NOTIFICATION_LISTENER_SERVICE` 保护，其余导出组件未发现可利用暴露面。
- 解析器对微信/QQ 真机模板的可见字段边界仍需真机样本验证；现有单测不覆盖上述误判与去重边界。
