# 04 枕边报领域引擎、校验与数据链路审查

## 审查范围

- `domain/briefing/**`、`data/briefing/**`、`data/ai/OpenAiBriefingEditorialProvider.kt`、`docs/briefing.schema.json`
- `data/db` 中 briefing/follow-up 相关表与 DAO、`PreSleepCheckRepository.kt` 的持续关注逻辑
- `RestSessionManager`/`AlarmTriggerReceiver` 的简报触发、`BriefingGenerationManager`/`BriefingRepository` 事务与恢复
- 相关简报单测

## 发现

### BRI-01【P1】只填 `evidenceIds`、不填 `eventIds` 可绕过取消/完成/过期事实绑定

- **证据**：`BriefingValidator.kt:80-91,98-126,169-182`
- **触发与影响**：AI 文章输出 `eventIds=[]`、`evidenceIds=[m1]`，且 `m1` 属于本会话已 `CANCELLED`/`RESOLVED` 或截止已过的事件时，允许通过；`linkedEvents` 为空，取消/解决/截止/紧急判定全部 false/null，`localMatch` 也为 null；AI 的 `latestStatus/nextAction` 原文保留。已取消事项可被重新写成“请立即处理”的活跃稿件，`isCancelledOrResolved=false`、`isUrgent=false`，且不会被标记降级。
- **建议**：禁止仅证据文章；按 evidenceId 反查所属事件，要求 `eventIds` 非空并覆盖证据所属事件；所有事实状态按证据与事件映射统一计算，不能信任 AI 是否填 eventIds。
- **置信度**：高，静态确认；现有测试只覆盖白名单外伪造 ID。

### BRI-02【P1】AI 可整体省略本地高风险事件和 `urgentAlert`，校验仍通过

- **证据**：`BriefingValidator.kt:201-238,270-293`；对照 `LocalBriefingGenerator.kt:193-212,289-295`
- **触发与影响**：本地基线中 HIGH/CRITICAL 事件应上头版和 `urgentAlert`；AI 仅输出一条引用普通消息的短讯（`leadArticles=[]`、`sections=[]`）即满足“有接地内容”，validator 判 Valid。最终 `firstUrgent` 只从 AI 文章找，`urgentAlert=null`、头版不再是高风险事件；本地 `leadArticles/urgentAlert` 未合并保留，仅 timelines/todos 仍在。
- **建议**：校验 AI 对本地高风险、未取消、紧急事件的覆盖；保留本地 `urgentAlert` 并强制合并/补回对应头条，漏报则整体回退本地版。
- **置信度**：高，静态确认。

### BRI-03【P1】AI 重复报道同一事件会复用 `articleId`，可触发 Compose 重复 key 崩溃与收藏串稿

- **证据**：`BriefingValidator.kt:147-148,201-216`；`feature/report/PillowPostComponents.kt:2094-2097,2120-2123,2513-2550,2619`
- **触发与影响**：同一事件同时进入 AI 的 leadArticles 与 sections（或同栏多次）时，每条都取 `localMatch.articleId`（如 `ev:<eventId>`），产生重复文章 ID。快读/头条/目录的 Lazy 列表使用 `articleId` 作 key，可能触发 Compose 重复 key 异常；普通模式下两篇文章共享同一收藏与“已处理”状态。
- **建议**：validator 按 eventId/articleId 去重或重新分配全局唯一 ID；禁止同一事件跨栏目重复；补重复输出模型样本测试。
- **置信度**：中高，取决于模型重复输出。

### BRI-04【P2】证据与事件无归属校验：可跨事件拼接事实、误报紧急或虚报已清理

- **证据**：`BriefingValidator.kt:98-110,122-125,134-141,169-179`；`BriefingScreen.kt:255-274`；`PillowPostComponents.kt:1077-1079,1392-1394`
- **触发与影响**：`eventIds=[evA]` 与 `evidenceIds=[mB]` 均在允许集合内即通过，不检查 `mB` 是否属于 evA/同一会话；可用 A 的截止与状态、B 的原文证据，`conversationId` 取 A 却展示 B 证据。只绑定 `linkedEvents.firstOrNull()` 的本地事实：同时引用活跃+已取消高风险事件时可强制“已取消”却保留 AI 的 nextAction，并因已取消高风险事件而 `isUrgent=true`。`purgedCount=totalLinkedCount-linkedMessages.size` 把仍存在只是 AI 未引用的证据虚报为“已清理不可见”。
- **建议**：建立 evidence→event 映射并强制同一归属/会话；合并全部引用事件的取消/完成/高风险状态；按事件全部证据计算 `viewable/purged`，不按 AI 引用子集。
- **置信度**：高，静态确认。

### BRI-05【P2】正常会话结束闹钟被计为“提前唤醒”，每期自动结束的简报都会误报

- **证据**：`LocalBriefingGenerator.kt:1004-1009,1030-1031`；`AlarmRingingService.kt:92-108`；`RingingActivity.kt:322-329`；`AlarmTriggerReceiver.kt:73-79`
- **触发与影响**：正常 SESSION_END 闹钟播放写 `AUDIO_PLAYED`，停止写 `USER_ACKNOWLEDGED`，之后才生成简报。`ctx.alarmExecutions` 包含该 SESSION_END 记录，`effectiveWakes` 只按状态统计不排除 planType，因此 `guardNote.actualWakeCount=1`并写“期间共触发 1 次提前唤醒”；若有事件唤醒还会重复累计。
- **建议**：关联 `WakePlanEntity.planType`，仅统计 `EVENT_WAKE`；补正常结束闹钟回归用例。
- **置信度**：高，静态链路完整。

### BRI-06【P2】仅改地点的“改为”被当成截止时间替换，旧截止步骤被划掉且标题误写改期

- **证据**：`EventProgressionAnalyzer.kt:26-30,244-258`；`EventClassifier.kt:88-94`；`HeadlineComposer.kt:205-220`
- **触发与影响**：旧消息含截止时间，后续“地点改为 B203”因通用替换词“改为”被判 `EXPLICIT_REPLACEMENT`；新消息无时间时 `timeChanged=true`，旧截止步骤被标 superseded（“时间/节点已被替代”），“改期”分类成立，标题可能取原事件截止生成“改至今日 15:00”，把未变时间误报成新时间。
- **建议**：只有新消息出现可解析的新时间或明确时间替换语义才 supersede 旧时间并判改期；地点/人员/格式变更归为补充或相应类型。
- **置信度**：中高，静态确认。

### BRI-07【P2】Validator 的安全、诚实与 schema 校验不完整

- **证据**：`BriefingValidator.kt:25-63,77-91,128-132,154-157,201-233,263-267,275-300,310-333`；`BriefingModels.kt:255-265`；`OpenAiBriefingEditorialProvider.kt:35-39,150-151`；`docs/briefing.schema.json:5-16,27-36,104-140`
- **触发与影响**：
  1. `allTextToCheck` 漏掉每篇的 `sourceLabel`、`timeLabel`，而输出优先采用 `raw.sourceLabel`，可伪造来源或夹带内部术语/脚本字样。
  2. 覆盖缺口守卫只查 `headline.contains("一切平静")`；正文写“平安无事/没有错过任何消息”仍放行，违反有缺口时不得声称平静的承诺。
  3. 宽松 JSON 与默认字段使缺必填 `schemaVersion`、额外字段、类型不符（含 FlexibleStringListSerializer 接受字符串为数组）均可过；超长/超量字段被静默 `take/filter` 裁掉而不标 Invalid。
  4. `containsUnsafeExecutableOrMarkup` 仅 7 个小写子串，未做实体/空白归一化；当前 UI 用 `Text` 纯文本，未证实存在 XSS sink，但不能兑现“HTML/Intent 安全”保证。
- **建议**：将 schema 所有字段纳入扫描；来源/时间由本地可信数据回填；覆盖缺口检查扩展到全文并回退诚实文案；严格校验 schema/上限/未知字段；安全过滤归一化。补对抗用例。
- **置信度**：高（实际 HTML 执行影响未证实）。

### BRI-08【P2】AI 返回 12 条 shortNews 时，本地“禁止云端会话”的短讯会被挤掉

- **证据**：`BriefingValidator.kt:218-233,240-245,271`
- **触发与影响**：先让 AI 的 shortNews `take(12)`，最后才 `(shortNews + blockedShortNews).take(12)`；存在仅本地受限会话且 AI 恰好返回 12 条时，本地短讯全部被截掉，用户看不到从未上云的受限会话消息。
- **建议**：先计算本地受限短讯并为其预留配额；超限时优先保留本地项；补“12 条 AI 短讯 + blocked 会话”测试。
- **置信度**：高，静态确认。

### BRI-09【P2】删除与迟到 AI 完成存在复活竞态；并发重新生成共用同一 revision

- **证据**：`BriefingGenerationManager.kt:186-212,235-269,306-318`；`BriefingRepository.kt:248-269`
- **触发与影响**：
  1. `upgradeIssueWithAi` 在锁内检查 `DELETED`，真正写 `upsertTask(COMPLETED)+saveIssue` 在之后另一个 `runTx`，事务内无再次 DELETED 校验；`deleteIssue` 不取同锁。删除若在检查后、写入事务前提交，AI 完成会把已删期刊重新插回并恢复任务。`recoverPendingOrMissingIssues` 的 saveIssue/upsertTask 更是无锁、无事务、无 DELETED 复核。
  2. `regenerateIssueWithAi` 在锁外读 revision 并计算 `nextRev`，并发两次会得到同一 revision、各发一次 AI 请求，后完成覆盖先完成，重复计费且 revision 不单调。
- **建议**：把状态/revision 校验+写 task+写 issue 合并为一个事务并条件更新；删除与升级共用 per-session mutex；并发重生成在锁内 CAS 递增后再发请求；补并发删除与双击重生成测试。
- **置信度**：中高，静态时序确认。

### BRI-10【P2】`incompleteAnalysisCount` 统计对象错误：把过期 AI 决策当未分析消息，真正未分析任务未计入

- **证据**：`BriefingInputBuilder.kt:143-149,189-190`；`LocalBriefingGenerator.kt:1035-1037`；`MessageAnalysisPipeline.kt:353-372,415-432`；`Daos.kt:396-397`；`MessageAnalysisDispatcher.kt:568-572`
- **触发与影响**：`incompleteCount = decisions.count { validationStatus=="STALE_DISCARDED" }`，同一事件可多条重复计数；而会话结束时 `expireTasksForSession` 只把 `analysis_tasks` 标 `EXPIRED`、不写 decision，`BriefingInputBuilder` 不查询该状态，真正未分析消息数为 0。值守手记可能对完全未分析消息称“无未完成分析”，或误报已分析但过期响应为未处理消息。
- **建议**：直接从 `analysis_tasks` 按 sessionId 统计 `EXPIRED`（以及异常残留 PENDING/RUNNING）并按 messageId 去重；将 STALE_DISCARDED 单列为过期响应指标。
- **置信度**：高，静态确认。

### BRI-11【P2】持续关注匹配过松且无消歧，普通新消息会被误判为“后续报道”并提前推进关注进度

- **证据**：`LocalBriefingGenerator.kt:1060-1111`；`BriefingInputBuilder.kt:150-170`；`BriefingGenerationManager.kt:360-381`；`PreSleepCheckRepository.kt:418`
- **触发与影响**：`matchFollowUp` 只要求同 conversationId、存在晚于上次评估的消息/事件且 `hasTopicOverlap`；短标题/少 token 时命中一个 token 即成立，停用词（安排/通知/消息/确认）还会先被去掉。如关注“实验报告安排”会被同群普通消息“实验报告成绩出来了”命中；多个 ACTIVE 关注取最早到期者，不比较匹配分数，也不限制同一期一关注只匹配一篇。命中后 `recordFollowUpProgress` 立即把 `lastEvaluatedSessionId`/updatedAt 推到本期结束，错误关联固化；`promoteToFollowUp` 新记录把 `sourceSessionId` 置空，导致前期期号/会话关联丢失。
- **建议**：提高主题阈值并融合事件类型/时间/发件人，多候选按分数排序，每期同一关注只匹配一次；仅真正接地到后续进展时推进 lastEvaluated；回填 sourceSessionId；补匹配与正常案例。
- **置信度**：中高，静态确认。

### BRI-12【P2】数据保留与简报清理遗漏 `persistent_followups`，终态关注摘要可长期明文留存

- **证据**：`DataRetentionManager.kt:11-27`；`Entities.kt:315-331`；`PreSleepCheckRepository.kt:403-472`；`BriefingRepository.kt:271-278`；`SettingsPrivacyAndSimSubpages.kt:179-188`
- **触发与影响**：`purgeExpiredData()` 清理消息/事件/简报等，但完全不调用 `persistentFollowUpDao` 清理；关注记录保存明文 `title/summary（event.reason）/conversationLabel/deadlineAtIso`；`markItemHandled/recordFollowUpProgress` 只更新状态不删除终态。`EXPIRED/COMPLETED/CANCELLED` 关注不会按 `summaryRetentionDays` 清理；清空简报也不包含关注（清空全部弹窗默认不勾选清除关注）。
- **建议**：明确关注生命周期；至少清理终态记录或单列保留期，清空摘要默认包含其派生关注；若需长留 ACTIVE，最小化并加密 title/summary；补保留测试。
- **置信度**：中高；终态保留策略需产品确认，但保留遗漏与明文存储为代码事实。

## 整体风险

- Validator 是唯一信任边界，但当前更接近输出过滤器：不完整性、字段漏扫、宽松解析、证据与事件不绑定、静默截断叠加，使 AI 可改写取消事实、丢失高风险提示、伪造来源或产出触发 Compose 崩溃的重复结构。
- 简报事实准确性风险高于排版：正常结束闹钟误计提前唤醒、地点变更误报改期、purged 计数虚高、未完成分析混用，已知测试未覆盖这些路径。
- 生命周期测试大多以 `database=null` 和内存 Dao 模拟 manager，未验证真实 Room 事务及删除/生成并发；本次未运行这些测试，相关结论为静态审查。
