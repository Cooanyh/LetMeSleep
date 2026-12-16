# LetMeSleep 代码审查回复与采纳决策（review_answer）

> 对照对象：`doc/review/README.md` 及 `01`–`09` 全部分册（共 97 项编号发现 + 7 项无编号补充 = 104 条，外加验证基线说明）  
> 核验基础：直接核对当前工作区磁盘源码（含 `22:17–22:22` 并行编辑后的状态），并对照 `AGENTS.md`、`docs/PRODUCT_SPEC.md`、`docs/ARCHITECTURE.md` 作出工程决策  
> 决策日期：2026-12-16

---

## 一、总体评估与核验结论

1. **代码事实核验结果**：经逐条对照当前磁盘源码，审查报告中的绝大部分静态问题**均真实存在**，且未在 `22:17–22:22` 的并行微调中被消除（仅个别行号及测试总数有小幅偏移：当前 `app/src/test` 为 32 个文件、**171** 个 `@Test`，审查快照时为 170 个）。
2. **整体判断**：**认同审查总结论——当前代码尚不能直接进入正式整夜真实值守验收**。`P0-01`（稍后提醒静音）、`P0-02`（模糊取消保护反向撤销高风险闹钟）以及会话并发/状态机、DND 隔离、AI 兜底覆写高风险事件、隐私清理与默认采集开关等 P1 问题直接触及 `AGENTS.md` 与 `PRODUCT_SPEC.md` 的底线承诺。
3. **独立取舍原则**（不盲从、不过度设计）：
   - **安全/执行闭环、隐私边界、事实一致性**：原则上**全部接受**，立即或优先修复。
   - **避免反伤兼容性或违背 MVP 约束**：对于可能导致真实 OpenAI-compatible 网关大面积回退本地兜底的“过严传输层拒收”、依赖真机折叠模板验证的解析规则一刀切删除、过重的密钥轮换框架、以及影响正常调试截屏的全局 `FLAG_SECURE`，采取**部分接受 / 调整落地方式**。
   - **严重度再校准**：同意主审将 `UIH-04` 校准为 P2；同时建议将 `CAP-11`（`LocalCipher` 失败静默返回空串覆盖可用 API Key）由 P3 提升至 P1/P2 优先级处理，将 `ALM-11/SET-07`（`singleTop` `onNewIntent` 不刷新 Compose 状态）统一按 P1 处理。

### 决策分布汇总（按模块全部 104 条）

| 分册 | 总条目 | 接受 | 部分接受（调整方案） | 重复项说明（随主项一并落实） |
|---|---:|---:|---:|---|
| `01` 通知采集与隐私 (`CAP-01`~`12`) | 12 | 10 | 2 (`CAP-02`, `CAP-03`) | — |
| `02` AI 与决策 (`AI-01`~`14` + 3 项补充) | 17 | 13 | 4 (`AI-04`, `AI-06`, `ICS`, `重试/预算`) | — |
| `03` 闹钟、勿扰与会话 (`ALM-01`~`12`) | 12 | 11 | 1 (`ALM-02`) | `ALM-10`↔`UIH-02`, `ALM-11`↔`SET-07` |
| `04` 枕边报引擎 (`BRI-01`~`12`) | 12 | 10 | 2 (`BRI-07`, `BRI-12`) | — |
| `05` 持久化与设置 (`PER-01`~`11`) | 11 | 10 | 1 (`PER-07`) | `PER-02`↔`CAP-07`, `PER-03`↔`CAP-03`, `PER-06`↔`CAP-05` |
| `06` 主壳与交互 (`UIH-01`~`12` + 4 项低优) | 16 | 14 | 2 (`UIH-04`, `UIH-12`) | `UIH-02`↔`ALM-10`, `UIH-03`↔`AI-09`, `UIH-05`↔`SET-10` |
| `07` 设置与响铃界面 (`SET-01`~`12`) | 12 | 12 | 0 | `SET-01`↔`ALM-01`, `SET-03`↔`AI-08`, `SET-06`↔`CAP-03`, `SET-07`↔`ALM-11`, `SET-09`↔`CAP-06/PER-04`, `SET-10`↔`UIH-05` |
| `08` 简报界面与发布 (`REP-01`~`12`) | 12 | 10 | 2 (`REP-04`, `REP-11`) | `REP-09`↔`PER-10` |
| **合计** | **104** | **90** | **14** | 跨模块重复项已标注关联，正文逐条全部列出 |

---

## 二、主审归并清单（`README.md`）快速对照

| 主审编号 | 问题摘要 | 关联分册条目 | 核验结论 | 采纳决策 |
|---|---|---|---|---|
| `P0-01` | 稍后提醒复用 token 被 `lastStoppedToken` 静音且忽略调度失败 | `ALM-01`, `SET-01` | 确认存在 | **接受（P0 立即修）** |
| `P0-02` | 模糊取消保护只改状态，仍用降级字段重算并撤销原高风险计划 | `AI-01` | 确认存在 | **接受（P0 立即修）** |
| `P1-01` | AI 兜底/校验失败覆盖已匹配高风险事件并取消计划 | `AI-02` | 确认存在 | **接受** |
| `P1-02` | 紧急一致性守卫漏掉 `urgency=UNKNOWN` | `AI-03` | 确认存在 | **接受** |
| `P1-03` | 模型输出严格 Schema 校验缺失 | `AI-04` | 确认存在 | **部分接受（折中校验）** |
| `P1-04` | 过期计划仍可响铃 | `ALM-02` | 确认存在 | **部分接受（调整宽限阈值）** |
| `P1-05` | `FIRING` 后取消盲区且 Service 不二次查库 | `ALM-03` | 确认存在 | **接受** |
| `P1-06` | 会话转换并发竞争与 `STARTING/ENDING` 崩溃恢复缺失 | `ALM-04`, `ALM-05` | 确认存在 | **接受** |
| `P1-07` | Outbox 并发 flush 用旧整行覆盖 `CANCELLED` | `ALM-06` | 确认存在 | **接受** |
| `P1-08` | DND 部分失败无补偿；诊断测试干扰活动会话 | `ALM-07`, `ALM-10`, `UIH-02` | 确认存在 | **接受** |
| `P1-09` | 重叠闹钟丢前计划 & `onNewIntent` 不刷新 Compose 状态 | `ALM-11`, `ALM-12`, `SET-07` | 确认存在 | **接受** |
| `P1-10` | 锁屏隐私保护被公共通知与标题绕过 | `SET-02` | 确认存在 | **接受** |
| `P1-11` | 清空与自动保留遗漏多张衍生明文表及活动状态 | `CAP-03`, `PER-03/04`, `SET-06/09` | 确认存在 | **部分接受（物理清理立即做，免除 `wake_plans` 全表加密）** |
| `P1-12` | AI 设置草稿 Key 自动外发 `/models`；切换预设泄密 | `SET-04` | 确认存在 | **接受** |
| `P1-13` | 云端 AI 边界未统一强制（回放、Base URL 授权、日程字段） | `AI-07/08`, `PER-09`, `SET-03` | 确认存在 | **接受** |
| `P1-14` | 未确认 `INFERRED` 发信人可命中个人级 `NEVER_WAKE` | `AI-09`, `UIH-03` | 确认存在 | **接受** |
| `P1-15` | `ALWAYS_WAKE/NEVER_WAKE` 硬规则永不匹配既有事件 | `AI-06` | 确认存在 | **部分接受（区分两种硬规则语义）** |
| `P1-16` | 微信/QQ 解析器正文关键词与冒号误判破坏会话键 | `CAP-01`, `CAP-02` | 确认存在 | **CAP-01 接受 / CAP-02 部分接受** |
| `P1-17` | 默认非休息期采集正文 & 冷启动默认 `AppSettings()` 竞态 | `PER-01`, `CAP-04` | 确认存在 | **接受（CAP-04 用 IO 协程门控）** |
| `P1-18` | 首页将 `DEGRADED` 会话显示为绿色“守护中/真实值守” | `UIH-01` | 确认存在 | **接受** |
| `P1-19` | 重开“睡前检查”或切时间窗静默清空已确认事项 | `UIH-05`, `SET-10` | 确认存在 | **接受** |
| `P1-20` | 枕边报“标记处理/恢复待处理”覆写/复活 `CANCELLED` 事件 | `REP-01` | 确认存在 | **接受** |
| `P1-21` | 枕边报 Validator 可被绕过、丢失高风险头条及复用 `articleId` | `BRI-01/02/03` | 确认存在 | **接受** |
| `P1-22` | 设置子页首帧默认值水合覆盖真实配置 | `SET-05` | 确认存在 | **接受** |

---

## 三、分模块逐条审查回复

### 1. `01-notification-capture-privacy.md`（通知采集、解析、隐私与安全）

- **CAP-01【P1】正文关键词被当作“小程序/公众号”分类依据** — **决策：接受**
  - **核验**：`NotificationParser.kt` 中微信/QQ 解析器确实对 `cleanedTitle.contains(...) || cleanedBody.contains(...)` 做全正文匹配。
  - **理由**：好友聊天提到“小程序”“微信支付”“公众号”极其常见，会直接污染 `conversationKey` 并让会话规则失效。应改为仅匹配标题或明确官方通知模板特征，并补充正文含关键词的负向测试。
- **CAP-02【P1】私聊正文含“短前缀: 内容”被误判成群聊并拆分发信人** — **决策：部分接受（调整方案采取）**
  - **核验**：`WeChatNotificationParser` 与 `QqNotificationParser` 均在 `isGroupConversation == false && conversationTitle == null` 时凭 `hasLikelySenderPrefix(cleanedBody)` 判为 `GROUP` 并拆掉冒号前内容。同时注意 `NotificationParserTest.kt:129-149` 依赖该逻辑处理部分 ROM 折叠单条群通知不传 `EXTRA_IS_GROUP_CONVERSATION` 的情况。
  - **理由**：私聊“老师：明天交报告”被强改 `GROUP` 与 `conversationKey` 不可接受，违反 `AGENTS.md` “不可见字段不可猜测”。但**不建议在未核实真机折叠群样本前直接一刀切删除单条群前缀解析**：应优先以 `isGroupConversation`、`conversationTitle`、`MessagingStyle` 判定群聊；对无群元数据仅含冒号的场景，**保持 `PRIVATE` 身份（或至少不将其混入已存在私聊键的跨类型漂移，不猜测发信人身份为真实成员）**，待真机补采 ROM 折叠群样本后再决定是否仅针对特定群名特征启用拆分。
- **CAP-03【P1】“清空全部本地业务数据”和自动保留遗漏多类衍生明文** — **决策：部分接受（物理清理与停会话立即做，衍生表加密暂缓）**
  - **核验**：`SettingsPrivacyAndSimSubpages.kt:177-188` 确实遗漏 `rest_sessions`（含明文 `watchIntentSnapshot`）、`wake_plans`、`outbox_operations`、`alarm_execution_records`、`GuardFeedbackRepository`（SharedPreferences 最多 300 条明文记录）及默认不勾选的 `persistent_followups`，且不停止活动会话/闹钟/DND。
  - **理由**：违反 `PRODUCT_SPEC` §9 数据清空承诺。立即采取：统一清理服务在清空前先弹窗确认并结束活动会话、取消 AlarmManager、停响铃与关闭自有 DND，再物理删除全部业务表与反馈存储，明确白名单（仅保留规则/基础连接配置与否）。对于 `wake_plans` 等短时计划表，`MessageAnalysisPipeline` 写入前已过 `SensitiveTextRedactor`，不必再为 `wake_plans` 单独上 Keystore 加密以免冷启动闹钟恢复受 Keystore 异常阻塞。
- **CAP-04【P2】冷启动默认 `AppSettings()` 竞争窗口** — **决策：接受（由 IO 协程门控，不在 Binder 线程阻塞）**
  - **核验**：`NotificationIngestorImpl.kt:57-58` 使用 `stateIn(..., SharingStarted.Eagerly, AppSettings())`，默认 `listenWeChat=true, captureOnlyDuringRest=false`。
  - **理由**：问题属实，但 `enqueue()` 运行在 `NotificationListenerService.onNotificationPosted` 的 Binder 线程，不能在回调里同步阻塞等待 DataStore。应保持 `enqueue()` 仅做轻量快照入队，在消费者协程 `processSnapshot()`（`Dispatchers.IO`）中等待首份真实 `settingsRepository.settings.first()` 加载完成后再决定是否过滤/落库。
- **CAP-05【P2】清空操作与通知队列/在途处理不串行导致数据复活** — **决策：接受**
  - **核验**：`clearAllCapturedData()` 未排空 `Channel(256)`，也未互斥等待在途 `processSnapshot`。
  - **理由**：加入写/清互斥锁 + 代际号（generation epoch），清空时丢弃积压队列并递增 epoch 拦截旧协程落库，成本极低。
- **CAP-06【P2】自动保留策略没有周期触发** — **决策：接受（轻量实现）**
  - **核验**：全仓仅 `LetMeSleepApp.onCreate` 和设置页手动保存按钮调用 `purgeExpiredData()`。
  - **理由**：NLS 使进程长期存活。无需复杂后台架构，增加每日 1 次的 `WorkManager` 周期清理并在会话开始/结束时顺带触发即可。
- **CAP-07【P2】`CONFIRMED` 会话按 `displayName` 回退匹配合并同名不同会话** — **决策：接受**
  - **核验**：`NotificationIngestorImpl.kt:117-118` 调用 `findConfirmedConversationByLabel` 仅按 `(app, displayName)` 合并不同 `conversationKey`。
  - **理由**：直接违背 `AGENTS.md` / `PRODUCT_SPEC` “不按同名合并不同会话”。需删除 label fallback，并在手动校准类型时保持稳定键或做显式迁移动作（与 CAP-01/02 修复配合）。
- **CAP-08【P2】去重指纹混入 2 秒时间桶** — **决策：接受**
  - **核验**：`NotificationParser.kt:99, 237, 286` 将 `postedAtMillis / 2000` 编入 SHA-256 指纹。
  - **理由**：同通知超过 2 秒重发会漏去重，同人 2 秒内连发两句“好的”会被误杀。应拆分“系统同通知更新（按 `notificationKey` + 内容/postTime）”与“新消息指纹”。
- **CAP-09【P2】诊断采样实际存全文、关闭不清空与说明不符** — **决策：接受**
  - **核验**：`LetMeSleepNotificationListenerService.kt:51-75` 保存完整 `text/bigText` 至 `textPreview`，关闭开关不清除 `_samples`，与界面“仅保留标题与可见性”文案矛盾。
  - **理由**：默认仅存脱敏/长度/可见性（或截断占位），同步更正说明，且在关闭采样或离开诊断页时自动清空内存样本。
- **CAP-10【P2】脱敏可被常见格式绕过；`STRICT` 模式正文中的联系人/群名仍上传** — **决策：接受**
  - **核验**：`SensitiveTextRedactor.kt` 未匹配 `-`/空格分隔的手机号/银行卡及 URL fragment/path token；`OpenAiCompatibleAiProvider.kt:342-430` 的 `STRICT` 未像 `OpenAiBriefingEditorialProvider` 那样把已知 `convMap`/`senderMap`/`aliases` 从正文中匿名化替换。
  - **理由**：隐私一致性高优先级缺陷，复用简报编辑 provider 的全局匿名映射逻辑即可修补。
- **CAP-11【P3】`LocalCipher.encrypt` 失败静默返回空串，丢失正文或覆盖已有 API Key** — **决策：接受（建议升为 P1/P2 优先处理）**
  - **核验**：`LocalCipher.kt:25-39` 吞异常返回 `""`，`SettingsConnectionSubpages.kt:512-547` 将 `""` 覆盖掉原有效密钥还提示成功。
  - **理由**：审查定 P3 偏低。加密失败返回 `Result<String>`，失败时中止写入并提示错误，绝不覆盖旧 Key 或写空密文。
- **CAP-12【P3】通知入库异常被静默吞掉且无覆盖缺口** — **决策：接受**
  - **核验**：`NotificationIngestorImpl.kt:61-65` 使用 `runCatching` 吞掉异常，无 `coverage_gaps` 记录且无事务。
  - **理由**：配合 PER-05 事务化入库，捕获失败后写入 `CoverageGapEntity` 并仅记录异常类名。

---

### 2. `02-analysis-ai-decision.md`（AI 调用、事件分析、策略与唤醒计算）

- **AI-01【P0】“模糊取消保护”只改状态，仍按降级风险/无截止重算并撤销原高风险闹钟** — **决策：接受（P0 立即修）**
  - **核验**：`EventAggregationEngine.kt:205-230` 触发 `isAmbiguousCancel` 时保留了 AI 的低 `risk`/`CAN_WAIT`/空截止，导致 `WakeTimeCalculator` 输出 `DEFER`/`IGNORE` 并覆盖原事件、取消旧 `WakePlan`。
  - **理由**：完全与保护意图相反的高危安全漏洞。命中模糊取消保护时，必须保留原事件的 `risk`/`urgency`/`deadlines` 与有效计划，仅追加证据与待确认说明，并补充带真实 `WakePlan` 的单元测试。
- **AI-02【P1】AI 失败/校验失败走本地兜底时覆盖已匹配的高风险事件并撤销计划** — **决策：接受**
  - **核验**：`LocalFallbackAnalyzer` 始终返回无截止且多为低风险，`EventMatcher` 在 `isFallback=true` 时按 bigram/更新词绑定已有事件，`MessageAnalysisPipeline.kt:463-482` 直接覆写并撤销计划。
  - **理由**：模型超时/断网绝不能撤销已确认的高风险闹钟。兜底或校验失败命中既有事件时，保留原事件关键字段与已有计划，仅挂载证据并标待复核。
- **AI-03【P1】紧急一致性保护漏掉 `urgency=UNKNOWN`** — **决策：接受**
  - **核验**：`UrgencyConsistencyGuard.kt:30-32` 仅检查 `CAN_WAIT` 或 `requiresUser == NO`，`urgency == UNKNOWN`（及无截止 `TIME_BOUND`）逃逸后落入 `IGNORE_TO_SUMMARY`。
  - **理由**：命中明确紧急求救词时，只要未达到 `HIGH/CRITICAL` 且 `IMMEDIATE`，均应强制兜底升级。
- **AI-04【P1】宽松 JSON 与模型默认值使缺少必填字段/额外字段仍判为 `VALID`** — **决策：部分接受（采用结构化折中方案）**
  - **核验**：`docs/decision.schema.json` 缺少 `matchedEventId`、`eventTitle`、`matchedWatchIntent`、`watchIntentEvidence` 4 个在用字段；`AiContractModels.kt` 对多个字段有默认值；`DecisionValidator` 未校验 `requiresUser == YES` 时 `evidenceIds` 非空，且超长 `reason` 只截断。
  - **理由**：**接受**同步 `decision.schema.json`、强制核心字段（`requiresUser`/`risk`/`urgency`/`eventStatus`/`reason`）非缺失合法、要求 `requiresUser == YES`（且有可用消息）时 `evidenceIds` 非空、以及对数组去重和非法类型校验。**不接受**在传输层因 `ignoreUnknownKeys = false` 或省略 `null` 字段（如 `interventionDeadlineAt`）就一刀切拒绝整次响应：实网中部分兼容 OpenAI 接口或非 strict 模式模型会省略可空字段或附带额外字段，过度拒收会导致大量可用分析坠回本地兜底，得不偿失。
- **AI-05【P2】提交冲突只丢弃 AI 结果，不重分析、不记缺口** — **决策：接受**
  - **核验**：`STALE_DISCARDED` 时主任务被置 `COMPLETED`、兄弟任务置 `SKIPPED`，整批消息永久跳过。
  - **理由**：冲突时应按新快照有界重新入队（如上限 2 次）或写入 `CoverageGapEntity`，避免静默漏分析。
- **AI-06【P2】`ALWAYS_WAKE`/`NEVER_WAKE` 本地硬规则不匹配既有事件** — **决策：部分接受（区分语义实施）**
  - **核验**：硬规则分支固定 `matchedEventId = null`、`validationStatus = "VALID"`，永远新建事件且不更新旧事件计划。
  - **理由**：对 `NEVER_WAKE`（规则变更或群内某成员被静默后）**必须**匹配并关闭/取消既有对应事件或计划，否则仍被旧闹钟叫醒；但对 `ALWAYS_WAKE`，应保持“匹配到有效新消息即必叫醒”的策略语义——可做保守事件关联便于归并上下文与简报展示，但**不能因新消息含“取消”词就用硬规则静默取消旧闹钟而跳过本次必唤醒**。
- **AI-07【P2】关闭“允许日程参与 AI”后作息/工作日/准备与通勤字段仍随 `userContext` 上传** — **决策：接受**
  - **核验**：`ScheduleContextBuilder.kt:73-82` 的 `sanitizeProfileForCloud(includeSchedule=false)` 漏清 `workdays`、`normalWakeTime`、`morningPrepMinutes`、`commuteMinutes`。
  - **理由**：明确违背用户关闭日程共享的意图，应在 `includeSchedule=false` 时全部清空/排除。
- **AI-08【P2】历史回放“允许重新发往云端 AI”绕过会话级禁止名单** — **决策：接受**
  - **核验**：`HistoricalSessionReplayer` 硬编码 `allowCloudAi=true`，且 `OpenAiCompatibleAiProvider` 未校验 `request.allowCloudAi` 与 `aiBlockedConversationIds`。
  - **理由**：隐私屏蔽名单必须在回放层与统一云端出口双重强制执行，`usedCloudReanalysis` 仅在真实成功调用后置真。
- **AI-09【P2】仅凭昵称推断、尚未确认的发信人可命中个人级 `NEVER_WAKE`** — **决策：接受**
  - **核验**：`PolicyResolver.kt:126-135` 只拦截 `UNKNOWN`，允许 `INFERRED` + `userConfirmed == false` 命中 `NEVER_WAKE`；`PolicyScreen` 也允许直接选并保存。
  - **理由**：明确违反 `AGENTS.md` §3.4 与 `PRODUCT_SPEC` §5.2。个人级 `NEVER_WAKE` 必须要求 `senderUserConfirmed && senderConfidence == CONFIRMED`，UI 对未确认身份禁用硬静默或先要求确认。
- **AI-10【P2】通知派生的会话名/历史事件标题放在“可信上下文”** — **决策：接受**
  - **核验**：`OpenAiCompatibleAiProvider.kt:465-517` 将 `conversationLabel` 与 `activeEvents` 置于 `untrustedMessages` 之外，系统提示要求参考二者。
  - **理由**：群名和历史标题均源自不可信通知输入，统一放入不可信数据区块并明确指令隔离，安全收益高、改造小。
- **AI-11【P2】无会话期间捕获的 `sessionId=null` 任务可在新会话开始后被分析** — **决策：接受**
  - **核验**：`MessageAnalysisDispatcher` 对 `task.sessionId == null` 不判为 `sessionEnded`，新会话启动后 30 分钟内可能将其纳入新会话。
  - **理由**：空闲期不创建待分析任务（或 `prepareTriage/commitBlock` 严格校验 `triggerMsg.sessionId == activeSession.id`），防止睡前旧消息污染新会话。
- **AI-12【P2】固定保护证据可被上下文窗口裁掉，AI 引用的证据关系未落库** — **决策：接受**
  - **核验**：`MAX_GROUP_BATCH_SIZE=20` > `maxMessages=12` 且先占满 batch；超字符限制时非 last batch 前优先删 pinned；`MessageAnalysisPipeline` 从不写入 `DEADLINE`/`RESOLUTION` 证据关系。
  - **理由**：先为 pinned 保留槽位与字符预算，并持久化校验后的 `deadlineEvidenceIds`/`resolutionEvidenceIds`，补齐可追溯证据链。
- **AI-13【P2】本地兜底在整段上下文上匹配紧急词导致误唤醒风暴** — **决策：接受**
  - **核验**：`LocalFallbackAnalyzer.kt:17-26` 对 `combinedText`（含历史上下文）匹配紧急/画像/交代词。
  - **理由**：窗口内有一条旧紧急消息会导致后续普通消息反复立即响铃，应仅以最新待分析批次消息为准（旧消息仅作事件背景）。
- **AI-14【P2】上下文窗口拼接顺序并非真正时间顺序** — **决策：接受**
  - **核验**：`ContextWindowBuilder.kt:24-32, 62-63` 按拼接顺序赋值 `orderIndex` 而非时间顺序。
  - **理由**：按 `(receivedAtMillis, messageId)` 排序即可修复，避免模型误判先后改期/取消关系。
- **02-其他-1：ICS 日历导入忽略 `COUNT/INTERVAL/EXDATE/RECURRENCE-ID/RDATE`** — **决策：部分接受（修复误导入，完整 RRULE 延后）**
  - **核验**：`IcsScheduleImporter.kt:110-166` 会把单次事件或 `COUNT=1` 转为永久每周循环槽位，且无 UI 提示。
  - **理由**：按 `PRODUCT_SPEC` §2.2 不在 MVP 建设完整 RFC 5545 日历引擎，但**必须修复“单次事件/`COUNT=1` 变成永久每周重复”的误导入缺陷**（跳过不支持的复杂规则或明确标记/过滤）并在界面告知导入能力边界。
- **02-其他-2：AI 重试/超时/会话预算竞态** — **决策：部分接受**
  - **核验**：`AiRetryPolicy` 为 `maxRetries = 3`（最多 4 次，注：原文称“最多重试 4 次”略偏差，实际最多重试 3 次），`SerializationException/JsonDecodingException` 也在重试列表中；无 OkHttp `callTimeout`；并发 3 路下 `aiRequestCount` 读改写可超发 2 次。
  - **理由**：加总 `callTimeout`、用原子计数控制会话预算均简单有效；JSON 解析异常最多重试 1 次即可（或直接兜底），减少耗时与费用浪费。
- **02-其他-3：分析链路测试缺口** — **决策：接受**
  - **理由**：随 AI-01~AI-14 修复同步补齐直接单测与回归用例。

---

### 3. `03-alarm-dnd-session.md`（闹钟、勿扰、会话生命周期与可靠执行）

- **ALM-01【P0】稍后提醒复用同一 token，下一次被 `lastStoppedToken` 静音；调度失败也被忽略** — **决策：接受（P0 立即修）**
  - **核验**：`RingingActivity.kt:381-395` 先 `stop()` 记录 `lastStoppedToken` 再同 ID/revision 重排；下次 `AlarmRingingService.onStartCommand` 命中 `token == lastStoppedToken` 在 `startForeground()` 前直接 `stopSelfResult`（还有 Android 8+ `ForegroundServiceDidNotStartInTimeException` 崩溃风险），计划滞留 `FIRING`；且忽略 `flushPending()` 错误。
  - **理由**：阻断级核心缺陷。每次调度/贪睡必须携带独立 `triggerNonce`/新代次（停响守卫仅拦截旧代次），并且**先确认调度/Outbox 成功后再停当前响铃**；若进入服务已被拦截也必须确保前台服务契约安全。
- **ALM-02【P1】触发复核不防过期：超过容忍时间的 `SCHEDULED` 计划仍会响铃** — **决策：接受（调整过期上限策略）**
  - **核验**：`AlarmTriggerReceiver.verifyAndFirePlan` 只拦提前 >30s，无迟到上限；`GRACE_PAST_MILLIS`（5 分钟）只在 `reconcileActiveSession` 检查。
  - **理由**：必须拦截严重过期计划（如系统时钟前跳或延误数小时）。但考虑到国产 ROM / Doze 偶发 1–5+ 分钟唤醒延迟，若触发入口把 5 分钟直接判死可能造成紧急 `EVENT_WAKE` 漏报。建议触发入口采用合理宽限上限（如 `SESSION_END` 10–15 分钟、`EVENT_WAKE` 结合事件最晚有效/截止窗口或 30 分钟上限），超限原子置 `EXPIRED` 并记录缺口。
- **ALM-03【P1】计划 claim 为 `FIRING` 后取消查询不再覆盖，Service 不二次复核** — **决策：接受**
  - **核验**：`getActivePlansForSession/Event` 仅查 `PENDING/SCHEDULED`；`endActiveSessionAndReturnId` 只停 `alarmSoundPlayer` 未调 `AlarmRingingService.stop()`；`AlarmRingingService` 不读库复核。
  - **理由**：取消范围应涵盖 `FIRING` 并停止响铃服务，Service 播放前/Activity 展示前应二次核对数据库计划/会话/事件状态。
- **ALM-04【P1】会话锁只保护结束路径；start/extend/end 并发竞争** — **决策：接受**
  - **核验**：`sessionTransitionMutex` 仅包住 `endActiveSessionAndReturnId`；`getActiveSession()` 排除 `ENDING` 导致结束尚未完成即可启动新会话并用共享 `KEY_RULE_ID`，随后被旧结束流程删掉 DND；`extendActiveSession` 用旧快照 `upsert` 可能复活已结束会话。
  - **理由**：统一使用 `sessionTransitionMutex` 保护全部会话状态变更（start/extend/end/handleWakeAction/degrade/reconcile），`ENDING` 仍阻止新会话启动，改用条件更新替代整行 `REPLACE`。
- **ALM-05【P1】进程死亡/重启不恢复 `STARTING`/`ENDING`** — **决策：接受**
  - **核验**：`reconcileOnStartupOrSystemChange` 对 `ENDING`（`getActiveSession()` 返回 null）直接跳过，对 `STARTING` 不推进也不回滚，无活跃会话时也不清孤儿 DND/pending outbox。
  - **理由**：启动对账必须覆盖 `STARTING`（重验推进或回滚 `FAILED`）、`ENDING`（幂等完成取消、关 DND 与结单）及孤儿 DND/Outbox 清理。
- **ALM-06【P1】Outbox `flushPending` 无互斥且整行 `REPLACE` 覆盖 `CANCELLED`** — **决策：接受**
  - **核验**：`OutboxProcessor` 无 `Mutex` 和事务，`flushPending()` 调度后直接 `upsertPlan(plan.copy(state="SCHEDULED"))` 可将并发 `CANCELLED` 覆盖复活。
  - **理由**：加入 `Mutex` + 数据库条件更新（终态 `CANCELLED`/`EXPIRED`/`ACKNOWLEDGED` 禁止被 `PENDING`/`SCHEDULED` 覆盖），彻底消除并发复活旧闹钟。
- **ALM-07【P1】自有 DND 部分失败无补偿；调用方普遍忽略 `enable/disableOwnRule` 结果** — **决策：接受**
  - **核验**：`AppOwnedDndController` 建规则后设状态失败不回滚删除；无权限时 `disableOwnRule` 删本地 `KEY_RULE_ID` 却返回 `Success`；`RestSessionManager` 忽略返回值且关闭失败仍标 `COMPLETED`。
  - **理由**：直接违背 `AGENTS.md` §3.6 与 `PRODUCT_SPEC` §3.4。必须按阶段回滚/保留待清理标记，结束失败保留故障态并提示用户手动恢复。
- **ALM-08【P1】过期的 `handleWakeAction` 回调可取消更高 revision 的已调度计划** — **决策：接受**
  - **核验**：`RestSessionManager.handleWakeAction` 不重读事件当前 `revision`，`old.revision(3) < revision(2)` 虽 false，但 `action == IGNORE_TO_SUMMARY || DEFER_TO_SESSION_END` 仍取消 rev3 计划；fast lane 与 PreSleep 路径绕过 `convMutex`。
  - **理由**：加锁并重读 DB 事件最新 `revision`/状态，过期回调直接丢弃，仅取消 `old.revision < revision` 的旧计划。
- **ALM-09【P2】Android 13+ 通知就绪检查只查运行时权限，不查应用通知总开关** — **决策：接受**
  - **核验**：`PermissionDiagnostics.inspectPostNotifications` 在 API 33+ 未调用 `NotificationManagerCompat.areNotificationsEnabled()`。
  - **理由**：API 33+ 需同时检查运行时权限与系统通知总开关。
- **ALM-10【P2】诊断“真实勿扰测试”共用 `KEY_RULE_ID`、忽略调度失败、测试后 DND 残留** — **决策：接受**
  - **核验**：诊断测试覆写活动会话的唯一 `KEY_RULE_ID`，点停止可删掉正式会话 DND；忽略 `scheduleTestAlarm` 失败；响铃页停测试闹钟不关闭 `probe-test` DND（`doc/progress.md` 第 74/83 行此前也已观察到该现象）。
  - **理由**：测试规则与正式会话规则分离独立 ID（或正式会话期间禁用测试），校验调度 `Result`，测试响铃停止时自动清理测试 DND。
- **ALM-11【P2，建议校准为 P1】`singleTop` RingingActivity 在 `onNewIntent` 不刷新 Compose 状态** — **决策：接受**
  - **核验**：`RingingActivity` 声明 `singleTop`，`onCreate` 用局部 `val` 捕获 intent 参数，触发 `onNewIntent` 时只 `setIntent` 不刷新界面与动作回调绑定的 `planId`/`token`。
  - **理由**：将所有响铃展示与动作参数提升为 `mutableStateOf` 状态，在 `onNewIntent` 同步更新并校验 token。
- **ALM-12【P1】多个事件闹钟重叠时只有一个活动 token/播放器，前一个被覆盖后无人收尾** — **决策：接受**
  - **核验**：`AlarmRingingService` 使用固定 `notificationId = 2002`、单一 `activeAlarmToken` 和单一播放句柄，后发闹钟会静默停掉未确认的前闹钟并使其停在 `FIRING`。
  - **理由**：遵守 `PRODUCT_SPEC` §8.2（不得丢弃或无限推迟较早计划）。在服务/界面维护待确认重叠闹钟集合或队列，支持合并展示或停止当前后自动恢复前一未确认计划。

---

### 4. `04-briefing-domain-data.md`（枕边报领域引擎、校验与数据链路）

- **BRI-01【P1】只填 `evidenceIds`、不填 `eventIds` 可绕过取消/完成/过期事实绑定** — **决策：接受**
  - **核验**：`BriefingValidator.kt:80-182` 未由 `evidenceIds` 反查所属事件，AI 填 `eventIds=[]` 即可把已取消事件伪装成活跃报道。
  - **理由**：禁绝仅凭证据绕过事件绑定；校验器必须通过 `evidence -> event` 映射强制合并所有关联事件的权威本地状态。
- **BRI-02【P1】AI 可整体省略本地高风险事件和 `urgentAlert`，校验仍通过** — **决策：接受**
  - **核验**：`BriefingValidator` 只检查非全空，AI 仅返回 1 条短讯即可丢弃本地 `urgentAlert` 和高风险头版。
  - **理由**：高风险/紧急未取消事件与 `urgentAlert` 为不可丢弃的安全底线，校验器须检查覆盖度并强制保留/补回或整体回退本地版。
- **BRI-03【P1】AI 重复报道同一事件复用 `articleId` 导致 Compose 重复 key 与收藏串稿** — **决策：接受**
  - **核验**：`BriefingValidator.kt:147-148` 对同事件多篇输出均分配 `ev:<eventId>`，与 `PillowPostComponents` 的 `LazyColumn` key 冲突。
  - **理由**：校验器按 `eventId` 去重禁止同事件跨栏重复报道，并保证最终全刊 `articleId` 唯一。
- **BRI-04【P2】证据与事件无归属校验、仅绑定 `firstOrNull()`、虚报 `purgedCount`** — **决策：接受**
  - **核验**：`BriefingValidator` 不校验 `evidenceId` 归属 `eventId`；混合状态仅看 `firstOrNull()`；`purgedCount` 用总证据减去 AI 引用子集，导致未引用证据误显示“已清理”。
  - **理由**：建立严格归属映射、聚合全部引用事件状态，并按真实未清理证据总数计算 `purgedCount`。
- **BRI-05【P2】正常会话结束闹钟被计为“提前唤醒”** — **决策：接受**
  - **核验**：`LocalBriefingGenerator.kt:1004-1009, 1028` 计算 `effectiveWakes` 未过滤 `planType == "EVENT_WAKE"`，`SESSION_END` 结束闹钟每次均被算作 1 次提前唤醒。
  - **理由**：事实错误必现，关联 `WakePlanEntity.planType` 仅统计 `EVENT_WAKE`。
- **BRI-06【P2】仅改地点的“改为”被当成截止时间替换并误报改期** — **决策：接受**
  - **核验**：`EventProgressionAnalyzer.kt:28, 244-258` 命中通用词“改为”即使新消息无时间也标 `timeChanged=true`，导致旧时间被划掉并错误生成“改至…”。
  - **理由**：仅当新步骤包含可解析的新时间或明确时间替换词时才标记时间替换与“改期”。
- **BRI-07【P2】Validator 的安全、诚实与 schema 校验不完整** — **决策：部分接受（折中方案采取）**
  - **核验**：`allTextToCheck` 漏检 `sourceLabel`/`timeLabel`；缺口检测只查 `headline.contains("一切平静")`；`containsUnsafeExecutableOrMarkup` 无归一化；宽松 JSON 接受缺 `schemaVersion` 等情况。
  - **理由**：**接受**全字段纳入术语/安全检查（并做基本空白/实体归一化）、`sourceLabel`/`timeLabel` 直接由本地可信映射回填、覆盖缺口校验扩展到 `introduction`/`closingNote` 常见同义句、校验 `schemaVersion == 1`。**不接受**对可空字段缺失或未知 JSON 键一刀切拒收（原因同 `AI-04`，避免兼容网关频繁回退本地版）。
- **BRI-08【P2】AI 返回 12 条 `shortNews` 时本地“禁止云端会话”短讯被挤掉** — **决策：接受**
  - **核验**：`BriefingValidator.kt:218-245, 271` 先截断 AI 12 条再拼接本地受限短讯最后 `.take(12)`。
  - **理由**：本地隐私受限消息不可因 AI 填满条数被吞掉，应先为 `blockedShortNews` 保留配额。
- **BRI-09【P2】删除与迟到 AI 完成存在复活竞态；并发重新生成共用同一 revision** — **决策：接受**
  - **核验**：`upgradeIssueWithAi` 读与 `runTx` 写分离且未校验 `DELETED`；`deleteIssue` 未取会话锁；`recoverPendingOrMissingIssues` 无锁无事务；`regenerateIssueWithAi` 在锁外计算 `nextRev`。
  - **理由**：统一使用 `lockFor(sessionId)` 并在同一 `runTx` 内完成 `DELETED` 校验与 revision CAS 递增。
- **BRI-10【P2】`incompleteAnalysisCount` 统计对象错误** — **决策：接受**
  - **核验**：`BriefingInputBuilder.kt:148` 用 `STALE_DISCARDED` 计数，完全未查询 `analysis_tasks` 中的 `EXPIRED`/`PENDING`/`RUNNING`。
  - **理由**：改为直接统计 `analysis_tasks` 未完成任务（按 `messageId` 去重）以保证值守手记诚实准确。
- **BRI-11【P2】持续关注匹配过松且无消歧，`sourceSessionId` 为空** — **决策：接受**
  - **核验**：`LocalBriefingGenerator.kt:1057-1109` 去停用词后短标题单 token 重叠即命中且直接取最先到期者；`promoteToFollowUp` 置 `sourceSessionId = null`。
  - **理由**：提高重叠阈值与打分排序、限制同一期每项最多匹配一次、仅有效进展才推进 `lastEvaluatedSessionId` 并回填 `sourceSessionId`。
- **BRI-12【P2】数据保留与简报清理遗漏 `persistent_followups`** — **决策：部分接受（区分终态与活跃态，保留活跃关注跨夜能力）**
  - **核验**：`purgeExpiredData()` 与 `clearAllBriefingData()` 均未清理 `persistent_followups`；清空全部弹窗默认不勾。
  - **理由**：活跃态 `ACTIVE` 跨夜关注是功能设计，因此**自动保留期应按 `summaryRetentionDays` 清理终态（`COMPLETED`/`CANCELLED`/`EXPIRED`）与超期关注**；而用户点击“清空全部本地业务数据”时应默认一并清理全部关注（或清晰提示并全清）。

---

### 5. `05-persistence-settings.md`（数据库、迁移、设置持久化与数据生命周期）

- **PER-01【P1】全新安装默认在非休息时段也采集并持久化通知正文** — **决策：接受**
  - **核验**：`AppSettingsRepository.kt:49` 默认 `captureOnlyDuringRest = false`。
  - **理由**：直接违背 `docs/PRODUCT_SPEC.md:225`“默认仅在休息会话内保存正文”。应把全新安装默认值改为 `true`，并在消息页/睡前检查延续现有明确提示引导用户按需自愿开启。
- **PER-02【P1】已确认会话按 `displayName` 回退匹配** — **决策：接受**（同 `CAP-07`，合并追踪）。
- **PER-03【P1】“清空全部本地业务数据”遗漏内容型表及活动会话** — **决策：接受**（同 `CAP-03`、`SET-06`，合并追踪）。
- **PER-04【P2】自动保留遗漏多表、`DEGRADED/RECOVERING` 会话且无事务** — **决策：接受**
  - **核验**：`DataRetentionManager.kt:11-27` 未清理 `wake_plans`、`outbox_operations`、终态 `persistent_followups`、`coverage_gaps`、`GuardFeedbackRepository` 与异常态 `rest_sessions`，且不在 `withTransaction` 中。
  - **理由**：补齐 DAO 清理逻辑并整体事务化（结合 `CAP-06` 周期触发）。
- **PER-05【P2】通知落库跨 5 次独立写入且无事务，忽略 `IGNORE` 返回 `-1L`** — **决策：接受**
  - **核验**：`NotificationIngestorImpl.kt:105-180` 无事务保护且忽略冲突返回值。
  - **理由**：落实 `docs/ARCHITECTURE.md` §4 的“Room 事务写入”，避免半写入或“有消息无任务”。
- **PER-06【P2】清空已捕获消息不排空/隔离在途队列** — **决策：接受**（同 `CAP-05`，合并追踪）。
- **PER-07【P2】`LocalCipher` 吞掉加密异常返回空串，缺密钥失效检测/恢复** — **决策：部分接受（分阶段实现）**
  - **核验**：`LocalCipher.kt:25-83` 吞异常返回 `""`，Keystore 密钥失效后会同别名静默建新钥导致旧密文静默不可解、`BriefingGenerationManager` 反复重建新期号。
  - **理由**：**立即接受**加密改 `Result`（不返回空串覆写、失败中止）与显式不可解密检测（提示用户清理/重建损坏记录，停止静默覆写）；**暂不建议**在 MVP 阶段建设复杂多版本密钥轮换与迁移系统，因 Android Keystore 本身不支持导出迁移旧密钥材料。
- **PER-08【P2】未关联事件的本地消息可反复“持续关注”导致重复闹钟** — **决策：接受**
  - **核验**：`PreSleepCheckRepository.kt:352-435` 对 `MESSAGE` 项每次插入新 `PersistentFollowUpEntity`（`sourceEventId = null`），重载后原消息卡片仍在，同时勾选会建立两条事件与闹钟。
  - **理由**：为关注记录增加稳定 `sourceMessageId` / 唯一 `sourceItemKey`，并在 `PreSleepCheckRepository` 中将已覆盖消息加入 `coveredMessageIds`。
- **PER-09【P2】云端 AI 发送许可未绑定 Base URL** — **决策：接受**
  - **核验**：`KEY_AI_CONSENT` 为独立布尔值，更换 Base URL 后仍保持 `true`。
  - **理由**：将授权绑定规范化 Base URL（或主机+路径前缀），更换服务地址自动撤销旧授权并要求重新确认。
- **PER-10【P3】迁移测试未真正执行 v1→v4，仅检查 JSON 列名与源码关键字** — **决策：接受**
  - **核验**：`DatabaseMigrationContractTest.kt` 确实只读 JSON schema 和源码文本，无 `room-testing` / Robolectric 真实执行测试。
  - **理由**：这是覆盖真机升级崩溃隐患的关键测试缺口，应引入 `MigrationTestHelper` 或 Robolectric SQLite 执行 v1/v2/v3→v4 迁移并造旧数据断言。
- **PER-11【P3】`BriefingRepository` 收藏/已读非事务 read-modify-write 并发覆盖** — **决策：接受**
  - **核验**：`toggleArticleBookmark` 和 `markArticleRead` 先读全行再 `REPLACE`。
  - **理由**：改为单列原子 `UPDATE` 或事务互斥写入，参考已有 `BriefingDao` 单列更新模式，改动极小。

---

### 6. `06-ui-shell-home-inbox-policy-diagnostics.md`（主壳、首页、消息、规则与诊断界面）

- **UIH-01【P1】真实值守已降级，首页仍显示绿色“守护中 / 真实值守”** — **决策：接受**
  - **核验**：`HomeScreen`、`MainActivity` 底栏、`AppleActiveGuardCard` 仅判断 `activeSession != null` 与 `guardMode == REAL`，`DEGRADED`（DND 已关）仍全绿呈现。
  - **理由**：直接违背 `PRODUCT_SPEC` 最高发布原则“不能让用户在错误的安全感中入睡”。所有状态展示必须严格由 `session.state` 驱动，降级时置顶告警并提供恢复/退出入口。
- **UIH-02【P1】诊断测试/停止按钮与活动会话共用唯一 DND 规则，并忽略调度失败** — **决策：接受**（同 `ALM-10`，合并追踪）。
- **UIH-03【P1】仅昵称推断、未确认的发信人可保存并命中个人级 `NEVER_WAKE`** — **决策：接受**（同 `AI-09`，合并追踪）。
- **UIH-04【P1，主审校准为 P2】“已听到”核验按钮没有测试凭据校验** — **决策：部分接受（按 P2 轻量测试凭据防误触采取，不做重型校验）**
  - **核验**：两个“已听到”按钮无条件可用且不核验是否真的触发过测试闹钟/开启过测试 DND。
  - **理由**：同意主审校准为 P2（用户本人可自证听到，非安全越权漏洞，重点是防止误点跳过真机响应校验）。只需在内存/配置记录当前能力指纹下“测试闹钟已调度且确实启动响铃/测试 DND 确实启用过”作为一次性凭据即可启用“已听到”，无需复杂加密凭证。
- **UIH-05【P1】重开“睡前交代与检查”后直接完成会静默清空已确认事项** — **决策：接受**（同 `SET-10`，在 Unified 层维护完整 `selectedItemsById`，加载态禁用完成）。
- **UIH-06【P2】首页本地偏好先用默认值水合，真实 DataStore 设置随后被忽略** — **决策：接受**
  - **核验**：`HomeScreen.kt:114, 184-202` 使用 `collectAsState(initial = AppSettings())`，且切换 Tab 重建时可能再次水合默认值。
  - **理由**：改用 `initial = null` 哨兵等待 DataStore 首份真实配置再水合。
- **UIH-07【P2】`ON_RESUME` 健康刷新闭包捕获首次组合的默认设置/旧状态** — **决策：接受**
  - **核验**：`HomeScreen` 和 `DiagnosticsScreen` 的 `DisposableEffect(lifecycleOwner)` 闭包捕获首帧 `settings`/`dndStatus`/`aiStatus`，导致切回前台时UI误显示“未核验”；且诊断页未监听 `nlsConnected`。
  - **理由**：在恢复刷新协程中直接从 repository 读取最新状态或使用 `rememberUpdatedState`，并纳入 `nlsConnected`。
- **UIH-08【P2】睡前检查“标已处理”对“本地新识别”消息空操作且持续关注后原卡仍存** — **决策：接受**
  - **核验**：`PreSleepCheckRepository.markItemHandled` 对 `eventId=null && followUpId=null` 的 `MESSAGE` 项无任何更新，界面却提示“已标记处理”。
  - **理由**：持久化“睡前检查已忽略/已处理消息”状态（或生成已解决记录），结合 `PER-08` 彻底消除空操作与重复卡片。
- **UIH-09【P2】新建规则触发器未消费，切回“唤醒规则”分段自动弹窗** — **决策：接受**
  - **核验**：`InboxScreen.kt:105-106, 404-409` 的 `createRuleTrigger` 只增不归零。
  - **理由**：在触发后消费归零或使用一次性事件（`SharedFlow`/回调置零），改动极小。
- **UIH-10【P2】“结束休息并查看简报”单次点击立即结束会话，无确认且紧邻“延后唤醒”** — **决策：接受**
  - **核验**：`HomeScreen.kt:873-886` 两按钮间隔仅 14dp，误触无确认即取消全部闹钟、退出 DND。
  - **理由**：高破坏性操作增加明确后果说明的二次确认框，并与延后按钮保持视觉分隔。
- **UIH-11【P2】规则页“最终命中预览”永远无法预览发信人规则、只看前 4 会话与最后一条 trace** — **决策：接受**
  - **核验**：`PolicyScreen.kt:393-425` 传参写死 `senderId = null, senderConfidence = UNKNOWN`、仅取前 4 个会话且仅显示 `trace.lastOrNull()`。
  - **理由**：对齐 `PRODUCT_SPEC` §5.2“冲突时显示最终命中路径，不能隐藏规则来源”，允许选择会话+发信人+模式并展示完整 trace。
- **UIH-12【P2】未防最近任务截图；采样说明只称“标题与可见性”实际存全文** — **决策：部分接受**
  - **核验**：采样不一致问题同 `CAP-09`；`MainActivity` 与 `AndroidManifest.xml` 无截图保护。
  - **理由**：采样不一致**全部接受**立即修。至于防最近任务截图：**不建议**给整个 `MainActivity` 全局加 `FLAG_SECURE`（会阻塞用户截屏反馈与真机 QA 视觉验收）；建议对 Android 13+ 使用 `setRecentsScreenshotEnabled(false)`（仅遮蔽最近任务缩略图、不影响日常截屏）或仅在包含明文消息详情/采样的子页提供按需/局部保护。
- **06-低优-1：时间/时长滚轮范围与首页滑轨范围不一致** — **决策：接受**
  - **理由**：同步滚轮与滑轨范围或滑轨展示实际范围标识，避免拖动跳变。
- **06-低优-2：API 33+ `POST_NOTIFICATIONS` 永久拒绝后未引导系统设置** — **决策：接受**
  - **理由**：记录请求结果与 `shouldShowRequestPermissionRationale`，二次拒绝后引导至应用通知设置页。
- **06-低优-3：启动/延后失败使用蓝色 `CheckCircle` 成功胶囊** — **决策：接受**
  - **理由**：明确区分成功态与失败态胶囊颜色与图标。
- **06-低优-4：自定义控件缺无障碍语义且触控区不足 48dp** — **决策：接受**（同 `SET-11`）。

---

### 7. `07-ui-settings-ringing.md`（设置界面与响铃界面）

- **SET-01【P0】稍后提醒复用同一 planId/revision 被 `lastStoppedToken` 丢弃** — **决策：接受**（同 `ALM-01`）。
- **SET-02【P1】锁屏隐私保护只遮正文，通知栏/锁屏通知和标题仍公开暴露，查看详情无需解锁** — **决策：接受**
  - **核验**：`AlarmRingingService`、`AlarmChannels.buildUrgentChannel`（`VISIBILITY_PUBLIC`）与 `RingingActivity` 标题均明文显示，`revealLockscreenDetail` 无解锁拦截。
  - **理由**：直接旁路用户开启的“锁屏隐藏消息详情”开关。开启保护时通知、渠道锁屏可见性及界面标题均须脱敏展示通用文案，查看详情通过 `KeyguardManager` 请求解锁验证。
- **SET-03【P1】历史回放“允许重新发往云端 AI”绕过会话级禁止云端名单** — **决策：接受**（同 `AI-08`）。
- **SET-04【P1】AI 设置页未保存时自动把草稿 API Key 发往当前 Base URL；切换预设可泄密** — **决策：接受**
  - **核验**：`SettingsConnectionSubpages.kt:283-298, 367-380` 在输入 >=16 字符后 900ms 自动联网拉取 `/models`，切换服务商预设不清空草稿 Key 会触发向新地址发旧 Key。
  - **理由**：绝对不可隐式自动外发凭据。移除自动联网 `LaunchedEffect`，仅在用户明确点击测试/拉取按钮时发起请求，切换预设时清空草稿 Key 或重置绑定。
- **SET-05【P1】设置子页把默认值当“已加载”导致覆盖已保存配置** — **决策：接受**
  - **核验**：AI、缓冲、隐私三个子页均用 `collectAsState(initial = AppSettings())` 触发单次水合，甚至会把加密保留的旧 Key 搭配默认 Base URL 写回。
  - **理由**：同 `UIH-06`，改用可空加载态并在首帧加载完成前禁用保存。
- **SET-06【P1】“清空全部本地业务数据”遗漏表且不停会话/闹钟** — **决策：接受**（同 `CAP-03`、`PER-03`）。
- **SET-07【P1】响铃页 `singleTop` 复用时 `onNewIntent` 不刷新 Compose 状态** — **决策：接受**（同 `ALM-11`）。
- **SET-08【P2】“当前连接状态：已连接”不可靠：非空即 `CONNECTED`，保存不重置，测试仅判 2xx** — **决策：接受**
  - **核验**：冷启动只看字段非空即标“已连接”；改错配置保存仍显示已连接；`testConnectionWithInputs` 仅判断 `resp.isSuccessful`。
  - **理由**：拆分 `CONFIGURED` / `VERIFIED` / `ERROR`，保存变更即重置验证态，测试连接校验响应结构。
- **SET-09【P2】保留期限清理仅在冷启动/手动保存运行且漏清表** — **决策：接受**（同 `CAP-06`、`PER-04`）。
- **SET-10【P2】统一睡前检查只提交“当前可见窗口”已选项** — **决策：接受**（同 `UIH-05`）。
- **SET-11【P2】全局 `IosSwitch` 无开关语义，多个触控目标小于 48dp** — **决策：接受**
  - **核验**：`IosComponents.kt:312-516` 中 `IosSwitch`（51×31dp）、步进器按钮（42×32dp）、分段控件（36dp 高）缺 `Role.Switch`/`toggleable`/`selected` 语义。
  - **理由**：对齐 `PRODUCT_SPEC` §4“支持基本 TalkBack”，补齐无障碍语义与最小 48dp 触控容器。
- **SET-12【P2】响铃页固定高度不可滚动，大字体易裁出底部控件；滑停无读屏替代** — **决策：接受**
  - **核验**：`RingingActivity.kt:215-412, 585-613` 主 `Column` 不可滚且时钟固定 `84.sp`，`SlideToStopBar` 无无障碍操作。
  - **理由**：改为自适应可滚动布局与动态字号上限，为滑停条添加无障碍自定义动作或无障碍可点击停止控件。

---

### 8. `08-ui-report-quality-release.md`（简报界面、测试质量与发布配置）

- **REP-01【P1】“标记处理/恢复待处理”覆写事件领域状态，并复活已取消事项** — **决策：接受**
  - **核验**：`BriefingScreen.kt:187-189, 351-364` 与 `BriefingRepository.markArticleHandled:213-246` 会把 `CANCELLED` 事件写回 `OPEN` 或 `RESOLVED`。
  - **理由**：严禁读者界面交互反向污染事件真实取消态。将“读者已读/归档整理标记”与事件生命周期状态解耦，或严格禁止改写任何 `CANCELLED` 事件状态。
- **REP-02【P2】显式目标失效时静默展示别的期刊/会话，审计页错配最近会话** — **决策：接受**
  - **核验**：`targetSessionId` 失效静默落到 `defaultIssue` 且不显示往期提示；超 20 条的历史刊/样报打开审计页拿 `recentSessions.firstOrNull()` 顶替。
  - **理由**：显式 `targetSessionId` 失效时展示“期刊不存在/已清理”态并清理父级选中状态；审计页按 ID 精准查库，样报禁用或显式标注来源。
- **REP-03【P2】文章详情弹层跨会话保留，后续收藏/标记写到新期刊** — **决策：接受**
  - **核验**：`activeDetail` 不绑定 `sessionId`，切刊后写入用新 `displayIssue.sessionId` 与旧 `articleId`。
  - **理由**：详情、TOC、通知条绑定 `owningSessionId`，切刊自动关闭/清空。
- **REP-04【P2】Activity 重建丢子页、归档筛选、样报预览、详情和沉浸模式状态** — **决策：部分接受（主导航与筛选必保，瞬态弹窗轻量处理）**
  - **核验**：`MainActivity` 的 `activeSubpage`、`archiveUiState` 及 `BriefingScreen` 诸多状态均仅使用 `remember`。
  - **理由**：`activeSubpage`（使 `AppSubpage` 实现 `Parcelable`）、`archiveUiState`、当前阅读模式属于用户核心位置与筛选上下文，**必须改为 `rememberSaveable`**；对于目录/关于本期等瞬态 BottomSheet，可按 ID 保存恢复或允许重建安全关闭，不必强求全量 UI 瞬态序列化。
- **REP-05【P2】值守报告派生数据对“同长度更新”不刷新，漏队列与决策键** — **决策：接受**
  - **核验**：`BriefingAuditSubpage.kt:151-197` 多个 `LaunchedEffect` 仅用 `.size` 作键，漏掉 `queueState` 与 `decisions`。
  - **理由**：改用完整不可变列表/状态快照或 `combine` 流派生，消除静默不刷新 Bug。
- **REP-06【P2】大字体/窄屏/横屏下关键布局截断挤压，“关于本期”弹层无法滚动** — **决策：接受**
  - **核验**：`AboutIssueSheetContent` 11 行无 `verticalScroll`；报头/工具栏/待办行刚性单行；档案馆头部固定挤压列表。
  - **理由**：`AboutIssueSheetContent` 加 `verticalScroll`，工具栏/待办动作改 `FlowRow`，档案馆头部纳入 `LazyColumn` header。
- **REP-07【P2】核心阅读操作触控区远小于 48dp，易误触父级或相邻动作** — **决策：接受**
  - **核验**：16dp 收藏图标、无内边距文字按钮直接嵌套在整卡 `.clickable` 内，TOC chip 约 30dp 高。
  - **理由**：扩大热区容器或重组动作栏，减少误触。
- **REP-08【P2】关键 Android UI/导航/交互零自动化测试；TOC 测试未断言 `itemIndex`** — **决策：接受**
  - **核验**：`PillowPostPhase3RegressionTest.kt:685-712` 名为断言精确索引却未断言任何 `itemIndex`；当前无 Robolectric/Compose UI 测试与 `androidTest`。
  - **理由**：立即补全 `itemIndex` 断言，逐步引入 Robolectric + Compose UI 测试和真机/模拟器 `androidTest` 覆盖核心组件链路。
- **REP-09【P2】Room v4 迁移测试只读 JSON/源码字符串，未真正执行 SQLite 迁移** — **决策：接受**（同 `PER-10`，合并追踪）。
- **REP-10【P3】档案馆搜索在每个按键的 composition 主线程扫描全部已解密正文** — **决策：接受**
  - **核验**：`BriefingArchiveScreen.kt:133-143` 在组合阶段同步调用 `BriefingRepository.filterIssues`。
  - **理由**：加 150–250ms debounce 并移至 `Dispatchers.Default` 异步计算，避免卡顿。
- **REP-11【P3】交付构建仍为 compile/target 35，release 不裁剪并保留未使用依赖** — **决策：部分接受（去冗余+开 R8 接受，SDK 升级先核验工具链）**
  - **核验**：`app/build.gradle.kts` 存在 `compileSdk = 35`、`targetSdk = 35`、`isMinifyEnabled = false`，且声明了未使用的 `navigation-compose`、`haze`、`haze-materials`。
  - **理由**：**接受**移除 3 个未使用依赖，并在正式发布收敛时开启 `isMinifyEnabled = true`（同步补齐 Serialization/Room/OkHttp 的 `proguard-rules.pro` 规则并实测 release 包）。**不建议**盲目把 `compileSdk/targetSdk` 硬写为 37：当前使用 `AGP 8.9.2`，应先确认本机已安装 SDK 平台与 AGP 官方支持的最高稳定 API 级别（如 35/36）及新版本行为变更后再行升级。
- **REP-12【P3】README/真机清单的数据库版本、测试规模和链接落后于工作区事实** — **决策：接受**
  - **核验**：`README.md:43` 仍写 Room v3 且 `../doc/progress.md` 路径指向仓库外；`DEVICE_TEST_CHECKLIST.md:5` 写 25 套件 130 项/v3；仓库根目录存在约 1.3 MB 未跟踪的 `replay_pid62452.log`。
  - **理由**：清理或忽略 `replay_pid62452.log`（绝不提交），并在本轮代码修复及复跑测试后同步更新文档版本号、测试数与相对路径链接。

---

### 9. `09-verification-baseline.md` 与修复顺序建议回应

- **验证基线核验**：`app/src/test` 当前实有 **32 个测试文件、171 个 `@Test`**（审查时为 170 个）。认同审查报告“JVM 单测全通过不代表 Android 组件、并发状态机、锁屏响铃与 Room 迁移可靠”的边界声明；后续所有修复合入后须在无并发构建干扰的稳定工作区重新完整运行 `testDebugUnitTest`、`assembleDebug`、`lintDebug` 及真机回归。
- **落地排期建议（整合调整版）**：
  1. **Batch 1（立即阻断闭环）**：`ALM-01/SET-01`（贪睡 token 与调度成功前置）、`AI-01`（模糊取消保护不覆写原高风险事件）、`AI-02/03`（兜底保护与 `UNKNOWN` 紧急守卫）、`ALM-11/SET-07`（`onNewIntent` 状态刷新）。
  2. **Batch 2（会话/闹钟/DND 权威状态机）**：`ALM-02`~`ALM-08`、`ALM-10/UIH-02`、`ALM-12`（全局会话互斥、Outbox 原子条件更新、服务二次核验、`STARTING/ENDING` 恢复、DND 补偿与测试隔离、多计划重叠收尾）。
  3. **Batch 3（隐私默认与清理/凭证安全）**：`PER-01`、`CAP-04`、`CAP-03/PER-03/SET-06`、`PER-04/CAP-06/SET-09`、`CAP-05/PER-05/06`、`CAP-09/10/11`、`SET-02/04`、`AI-07/08/10/11`、`PER-07/09`、`UIH-12`（默认仅休息期采集、清空全表停会话、AI 草稿 Key 不外发、回放与导出屏蔽统一、锁屏全渠道隐私保护）。
  4. **Batch 4（解析/规则/AI 质量巩固）**：`CAP-01/02/07/08/12`、`AI-04/05/06/09/12/13/14`、`UIH-03/11`、`02-其他`（ICS 防误导、重试与预算）。
  5. **Batch 5（简报引擎与 UI 交互/无障碍）**：`BRI-01`~`BRI-12`、`REP-01`~`REP-07/10`、`UIH-01/04/05/06/07/08/09/10` + 4 项 UI 低优、`SET-05/08/10/11/12`、`PER-08/11`。
  6. **Batch 6（测试基线与发布收敛）**：`PER-10/REP-09`（Room 真实迁移测试）、`REP-08`（UI/组件测试与 TOC `itemIndex` 断言）、`REP-11/12`（删冗余依赖、R8 收敛、文档同步与日志清理）。
