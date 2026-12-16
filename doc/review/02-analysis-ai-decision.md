# 02 AI 调用、事件分析、策略与唤醒计算审查

## 审查范围

- `data/ai/OpenAiCompatibleAiProvider.kt`、`data/analysis/**`、`domain/analysis/**`、`domain/policy/**`、`domain/scheduling/WakeTimeCalculator.kt`
- 共享 AI 基础设施、事件分析相关单测及 `MessageAnalysisPipeline` 提交/调度回调链路

## 发现

### AI-01【P0】“模糊取消保护”只改状态，仍按降级后的风险/无截止时间重算，并撤销原高风险闹钟

- **证据**：`domain/analysis/EventAggregationEngine.kt:205-229,296-337`；`data/analysis/MessageAnalysisPipeline.kt:338-343,463-482,536-548`；`data/session/RestSessionManager.kt:249-264`；测试 `MessageAnalysisConsistencyTest.kt:579-643`（未注入 `onWakeActionReady`、未 seed `WakePlan`）
- **触发与影响**：已有 `HIGH/CRITICAL` 事件和有效计划；后续含模糊措辞的更新被 AI 判为 `CANCELLED/RESOLVED`（`confidence<0.7`、有 `uncertainty`、命中模糊取消词）且 `matchedEventId` 指向该既有事件。保护逻辑只把 `eventStatus` 改为 `UPDATED`、必要时 `requiresUser=YES`，但保留 AI 给出的低 `risk`、`CAN_WAIT` 和空截止时间。随后 `WakeTimeCalculator` 通常算出 `DEFER_TO_SESSION_END`（或自然醒时 `IGNORE_TO_SUMMARY`），pipeline 用低风险/空截止时间覆盖原事件，`handleWakeAction` 因 `DEFER/IGNORE` 取消该事件全部既有计划。结果与原注释“保留原高风险计划等待本人确认”相反，高风险闹钟被撤销。
- **建议**：命中保护时不要基于被拒绝的取消决策重算；保留原事件 `risk/urgency/deadlines` 与既有计划，或仅记录待确认补充；禁止 pipeline 用降级决策覆盖原事件；增加带真实 `WakePlan` 和回调的回归测试。
- **置信度**：高，静态可确认（`matchedEventId=null` 时不会取消旧事件，此问题限定于匹配到既有事件的分支）。

### AI-02【P1】AI 失败/校验失败走本地兜底时，用低风险、空截止时间覆盖已匹配的高风险事件并撤销计划

- **证据**：`LocalFallbackAnalyzer.kt:11-73`；`EventMatcher.kt:22-46`；`EventAggregationEngine.kt:167-200`；`MessageAnalysisPipeline.kt:338-343,463-482,536-548`；`RestSessionManager.kt:249-264`
- **触发与影响**：已有带截止时间/高风险事件时，若 AI 超时、限流、断网或响应非法；后续消息含“取消/改期/延期/已解决”等更新词，或与事件标题 bigram 重叠，会被 `isFallback=true` 的 `EventMatcher` 绑定到原事件。兜底结果固定无截止时间且多为低风险/UNKNOWN，会覆盖原事件并取消计划，造成高风险漏报。
- **建议**：兜底/校验失败命中既有事件时保留原事件的风险、紧迫度、截止时间与计划，仅将该消息作为“待确认更新/证据”记录；恢复 AI 后重分析。
- **置信度**：高，静态可确认。

### AI-03【P1】紧急一致性保护漏掉 `urgency=UNKNOWN`，到期/明确求救信号可能只进摘要

- **证据**：`UrgencyConsistencyGuard.kt:29-43`；`AiContractModels.kt:53-59`；`WakeTimeCalculator.kt:58-78,97-136`
- **触发与影响**：消息含“救命/着火/快接电话/医院/马上/急救”等标记，AI 返回 `requiresUser=YES`、中低风险、`urgency=UNKNOWN`、无截止时间。保护只检查 `urgency==CAN_WAIT || requiresUser==NO`，不触发升级；计算器最终返回 `IGNORE_TO_SUMMARY`，紧急事件不响铃。
- **建议**：发现明确紧急标记时，只要 `urgency != IMMEDIATE` 或风险未达保守阈值就统一升级为 `YES/HIGH/IMMEDIATE`，不要以 `requiresUser`/仅 `CAN_WAIT` 为条件；补 `UNKNOWN` 用例。
- **置信度**：高，静态可确认。

### AI-04【P1】宽松 JSON 与模型默认值使缺少必填字段/额外字段的响应仍被判为 `VALID`

- **证据**：`OpenAiCompatibleAiProvider.kt:37-41,165-169`；`AiContractModels.kt:77-105`；`DecisionValidator.kt:20-107`；`docs/decision.schema.json:6-27,88-181`
- **触发与影响**：解析器开启 `ignoreUnknownKeys/isLenient/coerceInputValues`，`AiDecisionResponse` 的 `completionDeadlineAt/evidenceIds/confidence/preparationRequired/uncertainty/matchedEventId` 等均有默认值；缺失字段的响应被补齐后通过验证，而 `docs/decision.schema.json` 要求这些字段必填且 `additionalProperties=false`。同时 schema 文档未包含 `matchedEventId/eventTitle/matchedWatchIntent/watchIntentEvidence` 等实际使用字段，契约与实现漂移。缺失 `evidenceIds`/截止时间可被接受为合法决策（验证器也不要求需要介入时证据非空）。
- **建议**：解析层严格校验 required/additionalProperties/长度/枚举/数组去重，再映射领域模型；去掉会影响契约判定的默认值；同步 JSON Schema；补充缺字段、额外字段、空答案证据测试。
- **置信度**：高，静态可确认。

### AI-05【P2】提交冲突只丢弃 AI 结果，不重分析、不记缺口，消息被静默丢失

- **证据**：`MessageAnalysisPipeline.kt:353-373,403-446,530-548`；`MessageAnalysisDispatcher.kt:328-354`；`PreSleepCheckRepository.kt:392-400`；`BriefingRepository.kt:238-243`
- **触发与影响**：AI 在途期间用户把事件标记为已处理/解决，或事件 revision 并发更新；提交时 `liveEvent.status/revision` 不匹配，pipeline 只写 `STALE_DISCARDED` 日志并返回 null。dispatcher 仍把主任务置 `COMPLETED`、合并兄弟置 `SKIPPED`，不重试也不写 `CoverageGap`。该消息及整个合并批次永久不再分析。
- **建议**：提交冲突时有界重跑（新快照）或保留待重试/写入缺口/转为简报待确认；只在会话结束或消息删除时终止；补提交冲突后的去向测试。
- **置信度**：高，静态确认。

### AI-06【P2】`ALWAYS_WAKE`/`NEVER_WAKE` 本地硬规则不匹配既有事件，后续取消/改期无法撤销旧计划

- **证据**：`EventAggregationEngine.kt:47-107`；`MessageAnalysisPipeline.kt:321-343,447-448`；`EventMatcher.kt:18-20`
- **触发与影响**：会话命中硬规则且有 active 事件时，本地策略响应固定 `matchedEventId=null` 且 `validationStatus="VALID"`，`isFallback=false`，后续消息永远新建事件。旧事件保持 `OPEN`、旧 `WakePlan` 继续存在：`NEVER_WAKE` 下仍可能被旧事件闹钟叫醒；`ALWAYS_WAKE` 下“已取消”还会生成新的立即唤醒事件。
- **建议**：本地硬规则分支也做保守事件匹配或由引擎填 `matchedEventId`；区分“AI 明确新事件”和“本地规则未匹配”；补硬规则下改期/取消撤销旧计划测试。
- **置信度**：高，静态确认。

### AI-07【P2】关闭“允许日程参与 AI”后，作息/工作日/准备与通勤字段仍随 `userContext` 上传

- **证据**：`ScheduleContextBuilder.kt:73-82`；`OpenAiCompatibleAiProvider.kt:393-406,504`；`SettingsScheduleSubpages.kt:591-594`
- **触发与影响**：`enableScheduleInAi=false` 时 `buildMinimalSummary` 返回 null，但 `sanitizeProfileForCloud(includeSchedule=false)` 只清 `locations/weeklySchedule/specialExceptions`，仍保留 `workdays/normalWakeTime/morningPrepMinutes/commuteMinutes`；只要其他身份字段非空，它们会随 `userContext` 发往云端，超出用户关闭的日程共享范围。
- **建议**：`includeSchedule=false` 时这些字段置空或从上传 DTO 排除；增加上传 JSON 全字段断言。
- **置信度**：高，静态确认。

### AI-08【P2】历史回放“允许重新发往云端 AI”绕过会话级禁止名单

- **证据**：`HistoricalSessionReplayer.kt:117-135,266`；`HistoricalReplaySection.kt:142-171`；`MessageAnalysisPipeline.kt:286`；`OpenAiCompatibleAiProvider.kt:46-53`
- **触发与影响**：会话已加入 `aiBlockedConversationIds` 时，历史回放仍硬编码 `allowCloudAi=true`，provider 只检查全局隐私等级/总同意，不检查会话名单；被禁止会话的原文会被上传。`usedCloudReanalysis` 也可能在无成功调用时报告 true。
- **建议**：把会话屏蔽名单和隐私设置传入 replayer 过滤，且在统一云端出口再次强制校验；按实际成功调用统计。
- **置信度**：高，静态确认。

### AI-09【P2】仅凭昵称推断、用户尚未确认的发信人可命中个人级 `NEVER_WAKE`

- **证据**：`NotificationParser.kt:66-99,196-236`；`PolicyResolver.kt:126-135`；`PolicyScreen.kt:249-277`；`PolicyResolverTest.kt:35-43`
- **触发与影响**：微信/QQ 显示名发信人标为 `INFERRED`、`userConfirmed=false`；用户可在规则页直接选其为个人级规则并保存 `NEVER_WAKE`；解析器只拦截 `UNKNOWN`。同群他人改成相同昵称即复用同 `senderId`，可能命中个人硬静默，违反“未确认身份不得命中个人级完全静默”。
- **建议**：个人级 `NEVER_WAKE` 至少在 `senderUserConfirmed && senderConfidence==CONFIRMED` 时生效；规则页禁用未确认发信人的硬静默或先要求确认；补 `INFERRED` 用例。另见 `06-ui-shell-home-inbox-policy-diagnostics.md`。
- **置信度**：中高，静态确认。

### AI-10【P2】通知派生的会话名/历史事件标题被放在“可信上下文”，存在语义注入风险

- **证据**：`OpenAiCompatibleAiProvider.kt:465-517`；`MessageAnalysisPipeline.kt:268-289,449-455`
- **触发与影响**：系统提示只声明 `untrustedMessages` 不可信，并要求参考 `conversationLabel`、`activeEvents`；这些字段来自通知会话名和历史 AI/消息输出。群名改为指令、或前轮诱导出的 `eventTitle/reason` 可能在下一轮被模型当成规则，输出 schema 合法但语义被操纵的取消/暂缓/错误匹配；校验器只约束 ID，无法识别语义被劫持。
- **建议**：所有通知派生文本统一放入明确的不可信数据区并声明“只可当数据，不得改变规则”；可信用户配置单独隔离；补含注入群名/历史标题的对抗测试。
- **置信度**：中高，信任边界误分类为静态确认。

### AI-11【P2】无会话期间捕获的 `sessionId=null` 任务可在新会话开始后被分析，污染新会话

- **证据**：`NotificationIngestorImpl.kt:100-103,148-180`；`AppSettingsRepository.kt:49`；`MessageAnalysisDispatcher.kt:202-218,469-505`；`MessageAnalysisPipeline.kt:137-181`
- **触发与影响**：默认 `captureOnlyDuringRest=false`，无会话时仍建 `sessionId=null` 的 `PENDING` 任务。如果该任务在后台滞留到你开始新休息会话之后才领取（例如进程被杀/队列延迟），`sessionEnded` 条件对 `task.sessionId==null` 不成立，pipeline 会取当前新会话作为上下文，用睡前旧消息创建事件甚至唤醒；`expireTasksForSession(newId)` 也不会清掉它。
- **建议**：空闲消息不创建可执行分析任务；triage/commit 强制校验 `triggerMsg.sessionId != null && == activeSession.id`；补空闲消息+新会话启动回归测试。
- **置信度**：高（竞态窗口较窄）。

### AI-12【P2】证据链断裂：固定保护证据可被上下文窗口裁掉，AI 引用的证据关系未落库

- **证据**：`ContextWindowBuilder.kt:24-80`；`MessageAnalysisDispatcher.kt:625`；`MessageAnalysisPipeline.kt:229-243,483-491`；`Entities.kt:161-165`
- **触发与影响**：批大小上限 20 大于上下文 `maxMessages=12`；先占满 batch 槽位后 pinned 无法加入，字符超限时也优先删除非 batch 的 pinned。群短时聚合 ≥12 条时，旧高风险事件的截止/证据原文可能被挤出 AI 请求。即使 AI 正确引用了 pinned 旧消息，pipeline 也只把本批消息挂到事件上，所有关系写 `PRIMARY/CONTEXT`，从不写入 `DEADLINE/RESOLUTION` 或 AI 的 `evidenceIds`，导致证据不可追溯、简报/审计缺依据。
- **建议**：先为 pinned 预留槽位和字符预算；持久化经校验的 `evidenceIds/deadlineEvidenceIds/resolutionEvidenceIds` 及关系类型；补大批量聚合与证据落库测试。
- **置信度**：高，静态确认。

## 主审补充发现

### AI-13【P2】本地兜底在整段上下文上匹配紧急词，历史紧急消息会持续误唤醒后续无关消息

- **证据**：`domain/analysis/LocalFallbackAnalyzer.kt:11-19,31-32`（`combinedText` 包含整个上下文窗口，但常规提醒/取消词只看 `latestLower`）
- **触发与影响**：AI 不可用或校验失败时，只要同窗口内任一旧消息出现过“医院/电话/紧急/马上”等词，之后即使最新消息是“晚安”也会被判为 `YES/HIGH/IMMEDIATE` 并立即唤醒；在高频群聊中可造成误唤醒风暴。
- **建议**：紧急判断至少以最新待分析触发消息/本批新消息为边界，旧消息仅作为事件背景；为“旧紧急 + 新日常”补兜底回归测试。

### AI-14【P2】上下文窗口拼接顺序并非真正时间顺序

- **证据**：`domain/analysis/ContextWindowBuilder.kt:24-32,62-64`
- **触发与影响**：`allOrdered = pinnedEvidenceMessages + recentMessages + batchMessages` 后才做 `distinctBy`，`orderIndex` 取自拼接位置而非 `receivedAtMillis`；pinned 消息被固定排到所有 recent 消息之前，超出最近 50 条而被最后追加的 batch 旧消息可能排到最新消息之后。AI 收到非时间顺序对话，影响改期/取消等先后语义判断。
- **建议**：所有候选先按 `(receivedAtMillis, messageId)` 排序再选取与排序；补 pinned/recent/batch 交错的顺序断言。

## 其他范围与未覆盖项

- **日历导入限制**：`IcsScheduleImporter.kt:110-166,311-320` 仅处理 `FREQ/UNTIL/BYDAY`，忽略 `COUNT/INTERVAL/EXDATE/RECURRENCE-ID/RDATE`；`COUNT=1` 或隔周课程会变成每周重复时段，单次事件也会成为永久周时段，持续影响作息上下文。若只承诺该子集需在 UI 明示。
- **延迟与预算**：`AiRetryPolicy` 对 `SerializationException/JsonDecodingException` 最多重试 4 次；provider 的 connect/read/write 各自超时而非总调用超时，最坏耗时和费用被放大。按会话 AI 预算（`MessageAnalysisPipeline.kt:310`）在并发 3 路下存在读-改-写竞态，最多超发并发数-1 次。
- **测试缺口**：没有针对 `OpenAiCompatibleAiProvider` 解析/严格 Schema/重试、`UrgencyConsistencyGuard` 的直接测试；模糊取消、stale 丢弃、AI 兜底覆盖既有事件、`INFERRED` 发信人、空闲任务、上下文超限/顺序、历史回放屏蔽等均无回归用例。
