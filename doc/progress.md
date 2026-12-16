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

---

# 「枕边报 / THE PILLOW POST」简报系统彻底重构（2026-12-16 无声本地开发）

## 已完成内容
1. **独立报刊视觉体系与页面重构**（`PillowPostTheme.kt`, `PillowPostComponents.kt`, `PillowPostPreviewFixtures`, `BriefingScreen.kt`, `BriefingArchiveScreen.kt`, `MainActivity.kt`）：
   - 确立正式报刊名称「枕边报 / THE PILLOW POST」，底部保留「简报」入口并使底部导航栏随简报阅读主题协调配色。
   - 实现日间纸张（`#F5F0E6` 暖象牙纸底 + 缓存微粒纹理 + `#24211D` 油墨黑 + `#922F2F` 克制暗红）与夜间油墨（`#161412` 深暖墨 + `#ECE5D8` 暖白 + `#C89B6E` 铜金）及跟随系统切换。
   - 报头动态区分 `夜间睡眠版` / `午间小憩版` / `午后小憩版` / `傍晚休息版` / `临时休息版` 与对应时段问候语，持久化稳定唯一期号（`总第XXX期`）。
   - 支持默认直达今日最新期（今日无新刊时展示历史最近一期并明确标示实际日期）、首次创刊前状态与「创刊样报预览」（不入库）、零消息平静刊与覆盖缺口诚实提示、单条精简版面、事件追踪时间线、分类报道（宽屏双栏）、消息短讯、本地可信待办、值守手记与报尾。
   - 原技术统计与执行明细全面迁至独立「值守报告」（`BriefingAuditSubpage.kt`）。
2. **独立 AI 简报编辑引擎与本地降级**（`docs/briefing.schema.json`, `BriefingModels.kt`, `BriefingInputModels.kt`, `LocalBriefingGenerator.kt`, `BriefingValidator.kt`, `BriefingEditorialEngine.kt`, `OpenAiBriefingEditorialProvider.kt`, `BriefingInputBuilder.kt`）：
   - 严格按 `sessionId` 隔离输入，分离实时告警与报刊编辑职责；新增独立开关「允许云端 AI 编排枕边报」（默认关闭，须与总许可同时启用且遵守 `LOCAL_ONLY`、`STRICT` 全字段脱敏匿名化及会话级禁止云端名单）。
   - 校验 AI 输出的 `sessionId`、跨会话 `eventId`、合法 `evidenceId`、防注入/HTML/Intent 过滤，并以本地事件截止时间、取消/已处理状态与唤醒记录为权威事实；异常时无缝降级至 `LocalBriefingGenerator`。
3. **Room 数据库 v3 → v4 非破坏性迁移与统一结束流程**（`Entities.kt`, `Daos.kt`, `LetMeSleepDatabase.kt`, `4.json`, `BriefingRepository.kt`, `BriefingGenerationManager.kt`, `RestSessionManager.kt`, `RingingActivity.kt`, `AlarmTriggerReceiver.kt`, `AlarmChannels.kt`, `HomeScreen.kt`, `LetMeSleepApp.kt`）：
   - 新增 `briefing_issues`（正文经 `TextCipher` 加密持久化，搜索在 IO 线程解密匹配，无明文全文表）、`briefing_bookmarks`、`briefing_generation_tasks` 与 `MIGRATION_3_4`。
   - 区分 `EVENT_WAKE`（停止响铃可继续休息，不强行结束会话）与 `SESSION_END`（结束会话并自动生成报纸）；锁屏下不直接透出私人简报，后台结束发送静默无敏感内容通知；通过 `autoPresentedAtMillis` 与 `generationRevision` 实现幂等自动展示、重启任务恢复及防已删刊物复活。

## 验证状态（本地构建、单测、Lint 与 vivo V2309A 真机视觉验收）
- `testDebugUnitTest`：**29 套件 152 项测试全部通过**（0 失败，0 跳过；含 `PillowPostGeneratorAndValidatorTest`、`PillowPostRepositoryAndManagerTest` 与 `DatabaseMigrationContractTest` v1→v4 迁移校验）。
- `assembleDebug`：构建成功，`app/build/outputs/apk/debug/app-debug.apk`（21,979,110 字节）SHA-256 = `46A0E623655B040A1DD38134FF1A86443D872A882CAF94B3448FE0B292C90078`。
- `lintDebug`：**0 错误，90 警告**。
- **vivo V2309A (`10AE461CPJ0062Y`) 真机安装与视觉验收**：
  - 通过 `adb -P 5055 -s 10AE461CPJ0062Y install -r` 安装成功；Room `v3 → v4` 非破坏性迁移验证通过（`PRAGMA user_version = 4`，既有 14 条 `rest_sessions` 完整保留并自动生成 14 条本地 `briefing_issues`）。
  - 首轮截屏定位并修复 5 项视觉/细节问题：报头「夜刊」印章与「报」字重叠、矢量月星装饰按 px 绘制过小、顶栏版别重复、缺口文本残留 `(session=...)` 内部 ID、日间纸张主题下系统状态栏图标反色适配。
  - 二次真机复测截屏验证通过：夜间油墨真实会话刊、日间纸张（`#F5F0E6`）完整样报（报头/导读/头条/时间线/短讯/待办/手记/报尾）及「历史报刊档案馆」均渲染清晰、无重叠或漏字段；另需在后续白天人工实测中覆盖真实 AI 编辑接口响应及锁屏/后台结束自动流转场景。

---

# 枕边报第二阶段重构 · 新闻编辑质量、事实一致性与 P2 持续报道（2026-12-16 夜间无声开发）

## 本轮发现的问题与根因
1. **事件追踪误删有效补充要求**：`LocalBriefingGenerator.kt` 原逻辑只要事件处于 `UPDATED`/`CANCELLED`/`RESOLVED` 就将最后一条之前的所有步骤标记 `isSuperseded = true`，导致后续补充的格式、命名或日志要求被整条划掉。
2. **样报与生成器事实不一致**：`BriefingPreviewFixtures.fullNightIssue()` 中 `00:15—07:42` 实际间隔为 `7小时27分`（原硬编码 `7小时42分`），头条出处写 `"4 条相关消息"` 而 `evidenceIds` 仅 3 条；生成器此前未显式区分休前背景消息、已清理证据数量及已过截止时间措辞。
3. **机械字段堆叠与首屏/档案体验不足**：原头条正文下方盒子同时堆叠 `"明确截止 / 最新有效截止 / 与你的关系 / 建议处理"`，报头上下留白偏宽、`MastheadOrnament` 线条易看成 `C+`，事件时间线未默认折叠常规更新，档案馆筛选栏混用单篇收藏且缺少「隐藏无消息期刊」，删除按钮紧邻收藏易误触。
4. **跨期持续关注尚未闭环**：`PersistentFollowUpEntity` 已支持写入，但 `BriefingInputBuilder` 与生成器尚未安全关联后续会话中的同会话新进展生成「后续报道」。

## 已完成内容
1. **P0 事件进展语义判定与事实验证**（`EventProgressionAnalyzer.kt`, `LocalBriefingGenerator.kt`, `BriefingValidator.kt`, `BriefingInputBuilder.kt`, `BriefingPreviewFixtures.kt`, `BriefingModels.kt`, `BriefingInputModels.kt`）：
   - 新增 `EventProgressionAnalyzer` 区分 `NEW_REQUIREMENT` / `SUPPLEMENT` / `MODIFIED_REQUIREMENT` / `EXPLICIT_REPLACEMENT` / `CANCELLED` / `RESTORED` / `UNCONFIRMED` / `CONFLICT`；仅在存在明确替代时间或有效取消证据时标记 `isSuperseded = true`，保留有效补充要求不被划掉；「取消后恢复」会撤回取消标记并恢复原有效要求。
   - 统一由真实起止差值计算时长（样报 `00:15—07:42` 修正为 `7小时27分`），区分 `inRest` 与 `preRest` 前期背景消息，如实统计 `totalRelatedMessageCount` / `viewableEvidenceCount` / `purgedEvidenceCount`，对已过截止时间且未确认完成情况的事件输出 `"截止时间（…）已过，处理状态待确认"`（不武断判定未完成），并在 `BriefingValidator` 中拒绝系统内部字段泄漏及篡改本地过期/取消事实。
2. **P1 首屏阅读体验、新闻编辑层级、事件追踪与档案馆升级**（`PillowPostComponents.kt`, `BriefingScreen.kt`, `BriefingArchiveScreen.kt`, `MainActivity.kt`, `BriefingRepository.kt`, `OpenAiBriefingEditorialProvider.kt`）：
   - 压缩报头垂直间距并重绘实心弯月与双四角星矢量装饰（修复 `C+` 错觉），精简样报预览提示条，新增真实概览速览（`收录 X 条消息 · Y 篇报道 · Z 项待办`）与可跳转的克制紧急提示。
   - 移除机械的 `"与你的关系"` 等四行堆叠卡片，改用左红竖线引导的简洁 `"需你处理"` 提示并优化 AI 编辑 Prompt 的中文新闻取舍；普通事件进展支持默认折叠与变化摘要（重大/取消/冲突默认展开），`ArticleDetailSheetContent` 与页脚清晰解释可查/总计/已清理证据数及休前背景。
   - 「历史报刊档案馆」升级为 `全部报刊` / `收藏报刊` / `收藏报道` 三栏，改用不截断的 `FlowRow` 筛选与 `"隐藏无消息期刊"` 开关，将删除操作移入更多菜单（保留二次确认），无消息刊采用紧凑卡片，摘要剥离问候语并展示真实头条与统计；在 `MainActivity` 保留档案筛选与滚动状态，并在 `BriefingRepository` 为 `contentEncrypted` 解密与 JSON 解析增加缓存以消除列表重复反序列化卡顿。
3. **P2 跨期「持续关注」与「后续报道」闭环**（`BriefingInputBuilder.kt`, `LocalBriefingGenerator.kt`, `BriefingScreen.kt`, `PillowPostComponents.kt`）：
   - 严格按同 `conversationId` + 主题/原事件匹配且仅在存在 `lastEvaluatedAtMillis` 之后新更新时生成 `【后续报道】`（明确禁止跨应用/跨群按昵称匹配）；支持点击 `"查看前期报道"` 跳转前期刊物及在详情/待办行一键取消持续关注。

## 验证状态（本地构建、单测、Lint 与真机安装视觉验收）
- `assembleDebug`：构建成功，[app-debug.apk](file:///d:/antigravity-project/LetMeSleep/app/build/outputs/apk/debug/app-debug.apk)（`22,588,834` 字节）SHA-256 = `DD69BDEB2537AA88143EA00B5E3221EA63C1ABF401B46601008ECCE3BFAD2D34`（已通过 `adb -P 5055 -s 10AE461CPJ0062Y install -r` 安装至 vivo V2309A，设备端 `sha256sum` 一致）。
- `testDebugUnitTest`：**30 套件 161 项测试全部通过**（0 失败，0 跳过；含新增 `PillowPostPhase2RegressionTest` 9 项综合测试，覆盖全部 18 个合成场景与 P0/P1/P2 契约）。
- `lintDebug`：**0 错误，91 警告**。
- **真机实机视觉验收（vivo V2309A `10AE461CPJ0062Y`）**：
  - 首轮真机截屏定位并立即修复 3 项细节问题：报头单行中 `夜间睡眠版` 被截断为 `夜…` 改回双行无截断紧凑元数据、样报点击消息依据提示 `(0)` 补充示例原始消息展示、档案馆三栏标签与「选日期」对齐并消除换行空白。
  - 二轮/三轮真机截屏核对真实历史刊 `总第008期` 时发现旧版兜底原因残留 `(resolutionEvidenceIds ...)`，补充正文字段清洗与历史展示过滤并完成复测。
  - 最终实机截屏验证通过：真实历史刊（`总第007期 憩刊`）、日间纸张/夜间油墨创刊样报首屏、可展开消息依据弹窗及「历史报刊档案馆」三栏单行布局均渲染清晰、无重叠或截断；真实云端 AI 编辑接口响应及新自然睡醒/响铃流转待实网与白天人工实测进一步覆盖。

## 仍存在的问题与下一步建议
1. 白天解除静音限制后，可在实机覆盖安装当前 APK 并按真机清单核对 `360dp` 首屏渲染、日间/夜间油墨视觉与 3 栏档案馆交互截图。
2. 如需启用真实云端 AI 编辑，在配置有效 API Key 与勾选简报云端授权后，对脱敏合成样例执行一次端到端实测校验。

---

# 枕边报第三阶段 · 新闻编辑能力、真实出刊质量与沉浸式阅读体验（2026-12-16 夜间静默开发）

## 本轮发现的第二阶段遗留问题与根因
1. **新闻标题生成偏上游标签拼接**：`LocalBriefingGenerator` 此前仅作前缀剥离与生硬截断，遇到上游 `title` 为联系人昵称（如 `Coren`）、群名（如 `软件工程一班群`）或应用名（如 `微信`）时会直接当作头条标题，且无法对内容受限/极短寒暄保守降级。
2. **值守分析理由直接渗入新闻正文**：`ev.reason` 与唤醒决策中的内部术语（如 `建议尽快醒来处理`、`命中高风险规则`、`AI判定风险较高`、`本地兜底分析`、`IMMEDIATE` 等）可能直接拼接进报道正文，缺少与原始事实、醒后行动提示的严格边界。
3. **单维关键词分类误判风险**：分类同时参考 `ev.reason` 与文本关键词，导致诸如 `"建议提前准备"`、`"可以取消订阅"`、`"回家以后处理"` 存在触发错误变更类型或领域误判的隐患。
4. **中文标题断行与跨栏重复**：长标题未保护 `今日`/`15时`/时间数字/英文标识等原子词组，窄屏下易出现孤立末字（如 `"今\n日15时"`）；创刊样报与导读仍存在部分截止时间复述和概览统计未分拆（正式报道 vs 短讯）问题。
5. **阅读定位、多模式与跨期回链闭环不足**：缺少统一 `速读 / 标准 / 详读` 三模式切换、动态 `本期目录`、可退出沉浸阅读、「关于本期」透明度页，以及后续报道生成后回写 `PersistentFollowUpEntity` 与前期文章的双向索引。

## 已完成内容
1. **P0 新闻编辑、事实隔离与分类引擎**：
   - 新增 [HeadlineComposer.kt](file:///d:/antigravity-project/LetMeSleep/app/src/main/java/com/letmesleep/app/domain/briefing/HeadlineComposer.kt)：基于可见通知与已确认变更事实生成标题；禁止纯联系人/群名/应用名占位；对 `MISSING` 或简短模糊询问生成保守标题并设为 `allowAsLeadStory = false` 退出头版与紧急待办。
   - 新增 [EventClassifier.kt](file:///d:/antigravity-project/LetMeSleep/app/src/main/java/com/letmesleep/app/domain/briefing/EventClassifier.kt)：正交拆分「事件所属领域」与「事件变化类型」，仅使用真实可观测消息与结构化事件状态，隔离 `"建议提前准备"`、`"可以取消订阅"`、`"回家以后处理"` 等误判词。
   - 重构 [LocalBriefingGenerator.kt](file:///d:/antigravity-project/LetMeSleep/app/src/main/java/com/letmesleep/app/domain/briefing/LocalBriefingGenerator.kt)、[BriefingModels.kt](file:///d:/antigravity-project/LetMeSleep/app/src/main/java/com/letmesleep/app/domain/briefing/BriefingModels.kt)、[BriefingValidator.kt](file:///d:/antigravity-project/LetMeSleep/app/src/main/java/com/letmesleep/app/domain/briefing/BriefingValidator.kt) 与 [OpenAiBriefingEditorialProvider.kt](file:///d:/antigravity-project/LetMeSleep/app/src/main/java/com/letmesleep/app/data/ai/OpenAiBriefingEditorialProvider.kt)：彻底去除模板套话与值守术语正文泄漏，将内部研判隔离至文章详情可折叠 `"值守研判与唤醒记录"`，校验器拦截内部泄漏术语并返回降级标识与校验范围摘要。
2. **P1 智能中文断行、报头与沉浸阅读体验**：
   - 新增 [ChineseHeadlineFormatter.kt](file:///d:/antigravity-project/LetMeSleep/app/src/main/java/com/letmesleep/app/domain/briefing/ChineseHeadlineFormatter.kt) 与 `SmartNewspaperHeadline`（[PillowPostComponents.kt](file:///d:/antigravity-project/LetMeSleep/app/src/main/java/com/letmesleep/app/feature/report/PillowPostComponents.kt)）：使用原子分词与单次宽度计算实现多宽度智能平衡换行，保护 `今日`、`15时`、`12月16日` 与英文单词并避免末行 1–2 字孤儿。
   - 优化报头预览提示与 [BriefingPreviewFixtures.kt](file:///d:/antigravity-project/LetMeSleep/app/src/main/java/com/letmesleep/app/feature/report/BriefingPreviewFixtures.kt) 导读/标题去重；明确分拆 `articleCount` 与 `shortNewsCount` 概览统计。
   - 在 [BriefingScreen.kt](file:///d:/antigravity-project/LetMeSleep/app/src/main/java/com/letmesleep/app/feature/report/BriefingScreen.kt)、[PillowPostComponents.kt](file:///d:/antigravity-project/LetMeSleep/app/src/main/java/com/letmesleep/app/feature/report/PillowPostComponents.kt)、[AppSettingsRepository.kt](file:///d:/antigravity-project/LetMeSleep/app/src/main/java/com/letmesleep/app/data/settings/AppSettingsRepository.kt) 与 [MainActivity.kt](file:///d:/antigravity-project/LetMeSleep/app/src/main/java/com/letmesleep/app/MainActivity.kt) 实现：
     - `速读 / 标准 / 详读` 三种阅读模式切换（零 AI 重复调用、独立持久化默认偏好，速读保留紧急风险与监听缺口）。
     - 动态 `本期目录`（仅展示实际存在栏目，精确跳转对应列表项；按 `sessionId` 独立记忆阅读位置，删刊后清理；不向位置存储写入正文）。
     - 可控沉浸阅读模式（阅读开关 + 下滑顺滑收起底栏 / 上滑恢复 + `"退出沉浸"` 与 `"↑ 顶部"` + `BackHandler` 恢复，不影响其他 Tab）。
     - `"关于本期"` 出刊透明度面板（期号、版别、真实起止时长、统计分拆、AI/本地与降级标识、校验范围、监听覆盖，严格不显示 Key 与原文）。
3. **P2 跨期后续报道闭环完善**：
   - 在 [BriefingGenerationManager.kt](file:///d:/antigravity-project/LetMeSleep/app/src/main/java/com/letmesleep/app/data/briefing/BriefingGenerationManager.kt) 新增 `recordFollowUpProgress` 更新 `PersistentFollowUpEntity.lastEvaluatedSessionId`；前期历史报刊正文保持不可变快照，UI 仅在后期已刊出对应 `后续报道` 时按 `PersistentFollowUpEntity` 展示前往后续期刊跳转条（若后续期刊已删除则自动安全隐藏）。

## 验证状态（本地全量测试、构建、Lint 与真机视觉验收）
- `assembleDebug`：构建成功，[app-debug.apk](file:///d:/antigravity-project/LetMeSleep/app/build/outputs/apk/debug/app-debug.apk)（`21,952,453` 字节）SHA-256 = `E8E17DACD0221152946C519B12072387AD03FC1B25FAA286F9F70D6F2DEA9E20`。
- `testDebugUnitTest`：**31 套件 169 项测试全部通过**（`0 failures`, `0 errors`, `0 skipped`），包含既有 [PillowPostPhase2RegressionTest.kt](file:///d:/antigravity-project/LetMeSleep/app/src/test/java/com/letmesleep/app/domain/briefing/PillowPostPhase2RegressionTest.kt) 全部通过及新增 [PillowPostPhase3RegressionTest.kt](file:///d:/antigravity-project/LetMeSleep/app/src/test/java/com/letmesleep/app/domain/briefing/PillowPostPhase3RegressionTest.kt) 8 项综合回归测试。
- `lintDebug`：**0 错误，92 警告**。
- **真机安装与视觉验收（vivo V2309A `10AE461CPJ0062Y`，`1260×2800` / `560dpi` = `360×800dp`）**：
  - 首轮真机实测定位并立即修复 2 项真实问题：
    1. [PillowPostComponents.kt](file:///d:/antigravity-project/LetMeSleep/app/src/main/java/com/letmesleep/app/feature/report/PillowPostComponents.kt) 中 `remember { derivedStateOf { ... isImmersiveMode } }` 捕获了初始 `false` 值导致下滑后沉浸浮动条未显现，改用 `rememberUpdatedState(isImmersiveMode)` 并增加 `.navigationBarsPadding()` 防手势条遮挡。
    2. [ChineseHeadlineFormatter.kt](file:///d:/antigravity-project/LetMeSleep/app/src/main/java/com/letmesleep/app/domain/briefing/ChineseHeadlineFormatter.kt) 为次级标题补充 `"聚餐"` 等常用双字词组原子保护，消除 `"林同学询问周六聚\n餐时间与地点偏好"` 跨行拆词。
  - 二次重新构建并安装最新 APK 后，实机截屏验证全部通过：
    - `标准`、`速读`（`重点速览 · 不遗漏急事` + 红色截止提示）、`详读`（三步事件进展默认展开、旧截止划线且补充有效要求保留、底栏下滑自动收起）、`本期目录 · 第026期` 索引弹层与 `沉浸阅读`（全屏报刊排版 + 右下角 `目录 · ↑ 顶部 · 退出沉浸` 悬浮条）均渲染清晰、无重叠或截断；首轮亦已确认真实历史刊 `总第006期` 的 `关于本期 · 出刊信息` 弹窗展示正常。
  - **当前状态**：`0.2.0-mvp` 第三阶段代码、构建、全量单测、Lint 与真机视觉验收均已完成并交付可用。
  - **未验证/遗留项**：真实云端 OpenAI-compatible AI 编辑接口实网响应、自然睡眠/小憩自动出刊与响铃闭环待后续白天实测；工作区暂存有此前多阶段未提交代码与 `replay_pid62452.log`，待统一审阅清理后提交。
  - **下一步**：配置测试用 AI Key 并勾选云端授权后对脱敏合成会话执行一次实网 AI 编排验证，再按 Git 提交边界分批整理提交。
