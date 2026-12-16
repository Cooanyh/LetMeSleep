# 07 设置界面与响铃界面审查

## 审查范围

- `feature/settings/SettingsScreen.kt`、`SettingsConnectionSubpages.kt`、`SettingsPrivacyAndSimSubpages.kt`、`SettingsScheduleSubpages.kt`、`HistoricalReplaySection.kt`
- `feature/ringing/RingingActivity.kt`、`feature/diagnostics/DiagnosticsScreen.kt`（测试入口交叉核对）
- 设置保存、云端授权、隐私清理、历史回放、睡前检查与响铃/贪睡相关状态流转

## 发现

### SET-01【P0】稍后提醒复用同一 planId/revision，第二次响铃被 `lastStoppedToken` 直接丢弃

- **证据**：`RingingActivity.kt:381-391`；`AlarmRingingService.kt:49-51,82-86,229-231,260-266`；`OutboxProcessor.kt:13-14`；`AlarmTriggerReceiver.kt:168-186`
- **触发与影响**：非测试闹钟正常响铃后点“稍后提醒”，`AlarmRingingService.stop()` 把当前 token 写入 `lastStoppedToken`，随后用相同 planId/revision 调度。到点 Receiver claim 为 `FIRING` 并以同一 token 启动服务，`startForegroundService` 不抛异常，Service 在 `onStartCommand` 命中 guard 后直接停止；无声、无通知、无界面，计划停在 FIRING。与 ALM-01 同一缺陷。
- **建议**：贪睡生成新代次/新 planId/revision 或把 snoozeEpoch 纳入 token；停止守卫只拦截旧代次；调度成功前不要停当前响铃。补全链路贪睡测试。
- **置信度**：高，静态路径确定。

### SET-02【P1】锁屏隐私保护只遮正文区域，通知栏/锁屏通知和标题仍公开暴露

- **证据**：`AlarmRingingService.kt:164-172`；`RingingActivity.kt:234-244,260-269`；`AlarmChannels.kt:186`
- **触发与影响**：开启“锁屏隐藏消息详情”后，`hideContent` 只替换 `reason`；Activity 顶部标题（如“群名 · 事件标题”）始终明文，且“轻点查看详情”无需解锁即可展开。前台服务通知与渠道始终 `VISIBILITY_PUBLIC`，锁屏/通知栏直接展示原始 `title/reason`，旁路隐私开关。
- **建议**：开启保护时服务通知与锁屏页都使用通用文案/私有通知，原始内容仅解锁后显示；查看详情前要求解锁认证；同步调整渠道可见性并补 UI/通知测试。
- **置信度**：高，静态确认。

### SET-03【P1】历史回放“允许重新发往云端 AI”绕过会话级禁止云端名单

- **证据**：`HistoricalReplaySection.kt:167-171`；`HistoricalSessionReplayer.kt:117-135`；`OpenAiCompatibleAiProvider.kt:46-53`；对照 `MessageAnalysisPipeline.kt:286`、`InboxScreen.kt:321-333`
- **触发与影响**：会话已关闭“允许发往云端 AI 分析”且全局许可仍开时，历史回放打开“允许重新发往云端 AI”运行，replayer 对所有事件硬编码 `allowCloudAi=true`，provider 不检查 `aiBlockedConversationIds`。被禁止会话的历史原文被发送到第三方；且 `usedCloudReanalysis` 在没有成功调用时也可能为 true。与 AI-08 同源。
- **建议**：在 replayer 按事件 `conversationId` 过滤禁止名单，并在统一云端出口/provider 强制校验，不能由调用方参数绕过；按真实调用成功计数。
- **置信度**：高，静态数据流确认。

### SET-04【P1】AI 设置页在未保存时自动把草稿 API Key 发往当前 Base URL；切换预设可把旧 Key 发给新服务商

- **证据**：`SettingsConnectionSubpages.kt:283-297,367-378,454-457,387`；`OpenAiCompatibleAiProvider.kt:247-285`
- **触发与影响**：在 Key 输入框键入/粘贴长度 ≥16 后仅等待 900ms，`LaunchedEffect(apiKeyInput, baseUrl)` 即调用 `fetchModels(baseUrl, trimmedKey)` 发起真实 HTTP 请求；无需点保存、无需同意云端发送，尽管工具提示写明会自动拉取，同一页还写“未开启发送许可时…不发起网络请求”（454-457）自相矛盾。更重要的是草稿 Key 保留时切换服务商预设会改写 `baseUrl`，effect 重新触发并把原服务商 Key 作为 `Authorization: Bearer` 发往新服务商 `/models`，构成凭证外泄。
- **建议**：草稿变化不自动联网，仅在用户明确点击“拉取模型/测试/保存并测试”且确认的前提下请求；切换服务商清空草稿 Key 与缓存；Key 绑定规范化主机并要求确认目标地址；补模拟 HTTP 客户端断言无隐式网络调用。
- **置信度**：高，静态调用链明确，未实际抓包。

### SET-05【P1】设置子页把默认值当“已加载”，冷启动首帧可能忽略真实配置并在保存时覆盖已保存值

- **证据**：`SettingsConnectionSubpages.kt:245-281,506-528`；`SettingsScheduleSubpages.kt:93-112,214-230`；`SettingsPrivacyAndSimSubpages.kt:97-113,323-331`；`AppSettingsRepository.kt:66`
- **触发与影响**：首次进入 AI/缓冲/隐私子页时 `collectAsState(initial=AppSettings())` 先给默认对象，`LaunchedEffect(settings)` 在 DataStore 真实值回来前就可能置 `hydrated=true` 并永久忽略后续值；保存时把默认值整组写回，覆盖 Base URL、模型、发送许可、超时、单价、夜间/小憩缓冲、保留期限。AI 页 Key 留空时旧加密 Key 保留但 Base URL 可被改回默认，旧 Key 将被发往错误服务商。
- **建议**：使用可空加载态或 `Loaded(settings)`，收到真实 DataStore 值后再水合、启用保存；优先以持久值为单一数据源只提交用户改动；增加“已有非默认配置→首次打开→直接保存”回归。
- **置信度**：高，静态时序推断，未真机复现。

### SET-06【P1】“清空全部本地业务数据”遗漏会话、唤醒计划、Outbox 与执行记录，也不停止活动值守和闹钟

- **证据**：`SettingsPrivacyAndSimSubpages.kt:152-188,336-343`；`NotificationIngestorImpl.kt:240-246`；`Entities.kt:12-33,207-234`；`Daos.kt:316-320`
- **触发与影响**：确认清空后只删消息/通知记录/会话/发送者/任务/缺口/事件/证据/决策/简报（持续关注默认不删）。`rest_sessions`（含明文 `watchIntentSnapshot`）、`wake_plans`（明文标题/理由）、`outbox_operations`、`alarm_execution_records` 全部保留；活动会话的 DND、结束闹钟继续生效。用户以为全部清空，但睡前交代/事件摘要仍在，值守仍运行。与 CAP-03、PER-03 同源。
- **建议**：事务化统一清理服务：先按用户确认结束活动会话、取消 AlarmManager 所有计划、停止响铃与自有 DND，再清全部业务表（含 rest_sessions/wake_plans/outbox/alarm_execution_records/persistent_followups）与 DataStore 自由文本；明确保留白名单；补清理后计数/取消测试。
- **置信度**：高，静态确认。

### SET-07【P1】响铃页 `singleTop` 复用实例时 `onNewIntent` 不刷新 Compose 状态，第二个闹钟的操作作用于第一个计划

- **证据**：`AndroidManifest.xml:51-58`；`AlarmRingingService.kt:54-65`；`RingingActivity.kt:123-131,317-397,418-431`
- **触发与影响**：事件闹钟 A 的 RingingActivity 仍在栈顶时，事件/会话结束闹钟 B 触发，Service 以 `NEW_TASK|CLEAR_TOP` 启动 singleTop Activity，系统走 `onNewIntent`；该方法只 `setIntent` 与配置亮屏，Compose 中所有标题、原因、`planId`、`latestSafeMillis`、`repeatCount`、`isEventWake` 与按钮回调仍是 A。用户看到 A、点击停止/贪睡只更新 A，却停掉 B 的声音/服务；B 已 claim FIRING 永不确认/再响，若是结束闹钟则结束提醒丢失。与 ALM-11 同源。
- **建议**：Intent 参数改为可更新 Compose 状态并在 `onNewIntent` 同步刷新，或以新实例交付新 token；所有动作前校验 UI token 等于当前 active token 与数据库有效计划。
- **置信度**：高，静态生命周期推断。

### SET-08【P2】“当前连接状态：已连接”不可靠：字段非空即 CONNECTED，保存后不重置

- **证据**：`LetMeSleepApp.kt:26-28`；`OpenAiCompatibleAiProvider.kt:231-239,290-296`；`SettingsConnectionSubpages.kt:506-528,570-583`
- **触发与影响**：冷启动只要 Base URL、模型、密文 Key 非空即设 `CONNECTED`，从未请求验证；保存新错误地址/模型/Key 后状态不重置；测试连接只要 HTTP 2xx 即成功（错误网关页或模型不可用返回 200 也算通过）。用户和诊断页会被误导为 AI 可用。
- **建议**：拆分 `CONFIGURED/VERIFIED/ERROR`，绑定最近测试的配置摘要；保存即重置未验证；测试连接校验响应体结构与预期模型输出；UI 明示“已保存/已验证”。
- **置信度**：高，静态确认。

### SET-09【P2】保留期限清理只在冷启动或手动保存时运行，且漏清会话元数据、计划/Outbox

- **证据**：仅 `LetMeSleepApp.kt:25-29`、`SettingsPrivacyAndSimSubpages.kt:323-331` 调用 `purgeExpiredData`；`DataRetentionManager.kt:11-27`；`Entities.kt:52-79`
- **触发与影响**：前台服务/NLS 让进程存活多日时不自动清理，原文保留可能远超设置；清理后 `conversations` 明文群名、`sender_aliases` 姓名永久保留，`wake_plans`/`outbox_operations` 标题原因永久留存。与 CAP-06、PER-04 同源。
- **建议**：增加周期清理（WorkManager 或会话钩子）并保留启动兜底；给会话/别名增加最后出现时间并纳入保留；清理过期/孤立计划与 outbox；UI 显示上次清理时间与范围。
- **置信度**：高，静态确认。

### SET-10【P2】统一睡前检查只提交“当前可见窗口”的已选项，切时间窗或加载中确认会静默丢失已选事项

- **证据**：`UnifiedPreSleepSheet.kt:63-69,87-92,192-201`；`PreSleepCheckSheet.kt:108-129,233-252`
- **触发与影响**：在“最近 3 小时”勾选后切到“最近 1 小时”或报告重载（`report=null`, `visibleItems` 为空）时，`chosenItems=visibleItems.filter{selectedIds}` 排除已选项，但 `selectedIds` 仍显示已选；完成后父层确认列表变空，开始会话时保护计划缺失。与 UIH-05 同源。
- **建议**：Unified 层维护 `selectedItemsById`，随勾选/取消更新，不因窗口/加载态丢弃；加载中禁用“完成”。
- **置信度**：高，静态确认。

### SET-11【P2】全局 `IosSwitch` 无开关角色/标签/状态语义，TalkBack 无法读出开关含义与状态；多个触控目标小于 48dp

- **证据**：`ui/components/IosComponents.kt:312-345`（仅 `Box.clickable`，51×31dp，无 `Role.Switch/stateDescription/contentDescription`）；`:360-450`（步进器 ± 各 42×32dp）；`:454-514`（分段高 36dp）；设置页大量使用。
- **触发与影响**：开启 TalkBack 时开关只读成可点击对象，读不出哪个设置、开/关，难以可靠操作隐私授权、仅本地模式或云端许可；运动障碍用户也易误触小目标。
- **建议**：使用 `Modifier.toggleable(value, role=Role.Switch)` 或 Material3 Switch，合并行标题与语义描述，整行可切换，触控区域至少 48×48dp；补 Compose 无障碍语义测试。
- **置信度**：高，静态确认，未实机 TalkBack 验证。

### SET-12【P2】响铃页固定高度、不可滚动，大字体下停止/贪睡控件易被裁出屏幕；滑停无读屏替代

- **证据**：`RingingActivity.kt:215-244,309-410,475-479,525-533,578-622`
- **触发与影响**：大字 1.5–2.0、小屏或分屏下 84sp 时钟、状态胶囊、标题、信息卡与固定 48/50/66dp 按钮总高超出可视区，主 Column 不可滚动，底部“滑动停止/稍后提醒”可能被挤出；`SlideToStopBar` 的 `pointerInput` 没有语义/自定义无障碍操作，TalkBack 用户不能滑动停止，仅通知操作可绕过。
- **建议**：响应式/可滚动布局，沉浸页合理限制时钟字体或使用自适应尺寸；为滑停条加 `semantics` 进度/自定义操作或提供聚焦按钮替代；大字体/小屏/横屏做 UI 测试。
- **置信度**：中高，静态布局推断，未截图/真机验证。

## 整体风险

- 最高优先级：稍后提醒 token 复用（必现级逻辑缺陷）与 `onNewIntent` 状态陈旧，直接破坏安全唤醒闭环。
- 隐私控制缺少统一强制出口：历史回放绕过会话屏蔽、AI 设置自动外发草稿 Key、锁屏公共通知旁路隐藏开关、清空/自动保留不完整。
- 设置子页状态模型脆弱：默认 `AppSettings()` 首帧水合一并只接受一次，保存时整组回写，存在覆盖真实配置风险。
