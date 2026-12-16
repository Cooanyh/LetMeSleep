# 06 应用主壳、首页、消息、规则与诊断界面审查

## 审查范围

- `MainActivity.kt`、`AppSubpage.kt`
- `feature/home/HomeScreen.kt`、`UnifiedPreSleepSheet.kt`、`PreSleepCheckSheet.kt`
- `feature/inbox/InboxScreen.kt`、`feature/policy/PolicyScreen.kt`、`feature/diagnostics/DiagnosticsScreen.kt`
- 调用到的状态、权限、策略、DND、通知采集与测试闹钟链路

## 发现

### UIH-01【P1】真实值守已降级，首页仍显示绿色“守护中 / 真实值守”

- **证据**：`data/db/Daos.kt:16-17`（`observeActiveSession` 包含 DEGRADED/RECOVERING）；`HomeScreen.kt:522,552,797-835,861-871`；`ui/components/AppleHealthSleepCard.kt:491-496,527-537,583-589`；`MainActivity.kt:251,451-457`；`RestSessionManager.kt:307-312`
- **触发与影响**：真实值守因精确闹钟撤销、对账/调度失败进入 `DEGRADED` 后，DND 已解除，但首页标题仍“守护中”，主卡仍绿色“真实值守/已守护”，底栏仍亮绿色点；降级原因仅在点开“值守实况”后可见，形成虚假安全感。
- **建议**：标题、主卡颜色/图标、底栏状态全部由 `session.state` 驱动；DEGRADED/RECOVERING/STARTING 置顶展示告警、原因和退出/重试入口，禁止以绿色正常态呈现。
- **置信度**：高，静态确认。

### UIH-02【P1】诊断测试/停止按钮与活动会话共用唯一 DND 规则，并忽略调度失败

- **证据**：`DiagnosticsScreen.kt:392-404,408-426`；`AppOwnedDndController.kt:55-72,104-129`；`RestSessionManager.kt:107-114,197-220`；`TestAlarmController.kt:28-35`
- **触发与影响**：真实休息期间点诊断“停止 / 退勿扰”会删除当前会话唯一的自有 DND 规则，但会话仍 `ACTIVE/REAL`；“真实勿扰下 10 秒响铃测试”会把会话规则改为 `probe-test`，测试后/结束后仍可能留着 probe DND。若精确闹钟权限缺失（按钮只要求 `dndOk`），`scheduleTestAlarm` 实际失败却被忽略，仍提示已调度成功并留下 DND；滑动停止测试响铃也不清理 probe 规则。
- **建议**：测试规则与会话规则分离为独立 rule ID/条件；活动会话期间禁用或明确警告；检查调度 `Result` 失败立即回滚；测试结束自动清理；停止测试不得操作会话规则。与 `03-alarm-dnd-session.md` 的 ALM-10 重复记录。
- **置信度**：高，静态调用链确认。

### UIH-03【P1】仅昵称推断、未确认的发信人可保存并命中个人级 `NEVER_WAKE`

- **证据**：`PolicyScreen.kt:249-299,147,184-190`；`PolicyResolver.kt:126-135`；`NotificationParser.kt:69-83,98,199-221,236`；`MessageAnalysisPipeline.kt:160-171`；`NotificationIngestorImpl.kt:132-146`
- **触发与影响**：微信/QQ 常见昵称发信人为 `INFERRED` 且 `userConfirmed=false`，规则页列出所有别名（含“未确认身份”），默认选中第一项，未确认也可直接保存 `NEVER_WAKE`；解析器只拦截 `UNKNOWN`。于是未确认身份可命中个人硬静默，弹窗却声称不会，和 AGENTS 规则 4 冲突；同群其他成员改同名即复用同一 senderId。
- **建议**：个人级 `NEVER_WAKE` 至少要求 `senderUserConfirmed && senderConfidence==CONFIRMED`；未确认别名禁止选硬静默或强制先确认；补充 `INFERRED` 测试。与 AI-09 同源。
- **置信度**：高，静态确认。

### UIH-04【P1，主审校准为 P2】“已听到”核验按钮没有测试凭据校验，两次点击即可解锁真实值守

- **证据**：`DiagnosticsScreen.kt:429-475`；`AppSettingsRepository.kt:285-298`；`GuardReadinessEvaluator.kt:93-107,141-142`；`HomeScreen.kt:678-691`
- **触发与影响**：两个“已听到”TextButton 从不禁用，直接写核验时间戳与当前能力指纹；无需实际调度/触发测试闹钟，也无需 DND 测试处于开启。误触或为省事连点即可把 `READY` 变 `VERIFIED` 并放开真实值守。属于门禁缺少可验证凭据/防误触，而非外部攻击者绕过；用户本人始终可以自证“已听到”，故主审在总览中按 P2 处理。
- **建议**：核验绑定当前指纹下实际测试记录（调度成功、响铃回调到达、测试未取消/未超时）；DND 核验要求自有 DND 启用；取消或超时自动作废测试凭据，仓储层拒绝无凭据写入。
- **置信度**：高，静态确认。

### UIH-05【P1】重开“睡前交代与检查”后直接完成，会静默清空已确认的带入事项

- **证据**：`UnifiedPreSleepSheet.kt:60-69,87-91,192-201`；`PreSleepCheckSheet.kt:108-114,150`；`HomeScreen.kt:283-287,339-349,357-381`
- **触发与影响**：已确认若干事项后再次打开面板，默认停在“睡前交代”，事项面板未组合，`visibleItems` 为空；`selectedIds` 仍记住旧 ID，但 `chosenItems=visibleItems.filter{...}` 为空。点“完成”会用空列表覆盖父层 `confirmedPreSleepItems`，首页“带入 N 项”消失，开始真实值守时不再建立对应事件/唤醒计划。另一路径是已选项不在当前时间窗的 `visibleItems` 中也会被静默遗漏。
- **建议**：父层/Unified 层保存完整已确认 item 对象；完成时基于完整选择集合合并显式增删，不从当前标签页/时间窗派生列表计算；加载中禁用完成；补跨窗口与重开回归测试。与 SET-10 同源。
- **置信度**：高，静态确认。

### UIH-06【P2】首页本地偏好先用默认值水合，真实 DataStore 设置随后被忽略

- **证据**：`HomeScreen.kt:114,184-202`；`AppSettingsRepository.kt:17-39`；`MainActivity.kt:196-214`
- **触发与影响**：`collectAsState(initial=AppSettings())` 首帧即默认设置，`LaunchedEffect(settings)` 常先于 DataStore IO 发起并把 `prefsHydrated=true`；真实设置（上次模式、自定义起床时间、小憩时长、真实值守偏好）到达后被 `if (!prefsHydrated)` 拦住。每次从其他 Tab 回到首页又重新组合并再次可能水合默认值，用户可能按错误模式/时间确认开始。
- **建议**：使用可空加载态，等待首份真实 DataStore 值后再水合；不把默认 `AppSettings()` 当成已加载。
- **置信度**：高，静态时序推断。

### UIH-07【P2】`ON_RESUME` 健康刷新闭包捕获首次组合的默认设置/旧状态，误报未核验/未授权

- **证据**：`HomeScreen.kt:154-182`；`DiagnosticsScreen.kt:97-118,132-140`；`PermissionDiagnostics.kt:86-108`；`GuardReadinessEvaluator.kt:93-107,141-142`
- **触发与影响**：`DisposableEffect(lifecycleOwner)` 内的 observer 捕获首次组合的 `settings/dndRuleStatus/aiStatus`，从系统权限页/锁屏返回触发 ON_RESUME 时用默认校验戳 0、旧状态重新算并覆盖 `health`，显示“未核验/权限变化”并禁用真实值守，实际存储核验并未失效；Diagnostics 的 `LaunchedEffect` 也未纳入 `nlsConnected`。
- **建议**：刷新协程内直接读取最新仓储值或用 `rememberUpdatedState`；移除重复竞争刷新；诊断页纳入监听连接状态。
- **置信度**：高，静态 Compose 闭包语义确认。

### UIH-08【P2】睡前检查“标已处理”对“本地新识别”消息是空操作，却提示已处理

- **证据**：`PreSleepCheckSheet.kt:327-338`；`PreSleepCheckRepository.kt:392-401,276-319,352-373,386`
- **触发与影响**：MESSAGE 来源的“本地新识别”事项 `eventId=null,followUpId=null`，`markItemHandled` 无可更新对象；reload 后同一条未关联消息以同一 `msg:` 项重新出现且仍可被选入值守。点“持续关注”也只新建 follow-up，原消息卡继续存在，造成重复候选。
- **建议**：持久化被处理/忽略消息状态，或生成 RESOLVED 事件并关联证据；`runCheck` 过滤已处理/已被 follow-up 覆盖消息；补回归测试。
- **置信度**：高，静态数据流确认。

### UIH-09【P2】新建规则触发器未消费，切回“唤醒规则”分段会自动弹出新建规则面板

- **证据**：`InboxScreen.kt:104-105,388-391,403-408`；`PolicyScreen.kt:116-120`
- **触发与影响**：点过一次“+”使 `createRuleTrigger` 变为正数；关闭/保存面板后切到“通知归档”再切回“唤醒规则”，`PolicyRulesContent` 重新进入组合，`LaunchedEffect(createRuleTrigger)` 以旧值再次运行并自动弹出“新建规则”。用户可能误保存一条规则。
- **建议**：触发后回调消费回归零/使用一次性事件（SharedFlow/Channel）或把触发事件放到点击处直接打开。
- **置信度**：高，静态确认。

### UIH-10【P2】“结束休息并查看简报”单次点击立即结束会话，无确认且紧邻“延后唤醒”

- **证据**：`HomeScreen.kt:873-886,597-602`；`RestSessionManager.kt:197-220`
- **触发与影响**：值守中“延后唤醒 10 分钟”与红色“结束休息并查看简报”同组且仅 14dp 间距，点击结束无确认；立即取消所有活动计划、关闭 DND、停响铃、完成会话并清掉一次性睡前交代。误触会让用户在最需要唤醒保护时失去保障。
- **建议**：确认对话框明确列出“解除勿扰、取消待唤醒计划、结束会话”；与延后按钮分隔；响铃期间区分“停止本轮响铃继续休息”和“结束会话”。
- **置信度**：高，静态路径确认。

### UIH-11【P2】规则页“最终命中预览”永远无法预览发信人规则，只覆盖前 4 个会话且只显示最后一条 trace

- **证据**：`PolicyScreen.kt:393-409,417-425`；`PolicyResolver.kt:108-119`；`docs/PRODUCT_SPEC.md:136,238`
- **触发与影响**：预览仅取 `conversations.take(4)` 且 `MessageSource.senderId=null`、`senderConfidence=UNKNOWN`，因此 `CONVERSATION_SENDER` 与 `CONFIRMED_CONTACT` 规则不可能参与预览；只展示 `trace.lastOrNull()`，看不出完整继承/覆盖与安全拦截路径。用户保存发信人硬静默后预览仍显示会话/应用结果，容易误判。
- **建议**：预览选择器支持任意会话+指定发信人/模式；使用实际解析入参；展示完整 trace（含被跳过/拦截原因、模式优先级与命中规则）；不要截断。
- **置信度**：高，静态确认。

### UIH-12【P2】隐私边界与说明不一致：未防最近任务截图；采样说明只称“标题与可见性”实际保留并展示正文

- **证据**：`MainActivity.kt:99-111`、`AndroidManifest.xml:40-49` 未设置 `FLAG_SECURE`/最近任务截图保护；`InboxScreen.kt:572-576` 原样展示解密正文；`DiagnosticsScreen.kt:496-498,517-521,545-557` 说明称只保留标题与可见性；`LetMeSleepNotificationListenerService.kt:51-74` 实际存完整 `text/bigText`
- **触发与影响**：应用切后台时系统最近任务缩略图可能包含解密的私聊正文；诊断采样保留并展示全文，离开页面/关闭开关不会自动清空。实际暴露依赖 OEM 最近任务行为，属静态隐私风险。
- **建议**：对消息/采样页面启用 `FLAG_SECURE`（或在合适 API 禁用最近任务截图）；采样默认只保留脱敏占位/长度/可见性；若确需正文预览须更正说明并单独取得同意，离开诊断页/切后台/关闭采样时自动清空。
- **置信度**：高（说明不一致与安全标志缺失确定；实际缩略图需真机确认）。

## 低优先级补充（未单列）

- 时间/时长滚轮范围（0–23 时、5–180 分）大于首页滑轨范围（04:00–12:00、5–90 分），选择范围外值时滑块位置失真且拖动跳变（`IosWheelPicker.kt:150,229-232` 对 `AppleHealthSleepCard.kt:160-180,256-270`）。
- Android 13+ `POST_NOTIFICATIONS` 被永久拒绝后仍只重复 `RequestPermission`，未跳系统设置兜底（`DiagnosticsScreen.kt:126-130,259-265`）。
- 启动/延后失败也使用蓝色 `CheckCircle` 成功胶囊（`HomeScreen.kt:384-387,763-770`）。
- 自绘 Switch/FilterPill/分段控件缺 `ToggleableState/selected` 语义，开关仅 31dp 高，TalkBack/大字体支持不足（`IosComponents.kt:331-345,454-515,519-563`）。
