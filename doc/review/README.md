# LetMeSleep 全量代码审查总览

> 审查对象：`main` 工作区（HEAD `805fba2` + 未提交/未跟踪改动；结论以 2026-12-16 21:46–22:16 的审查快照为准）  
> 审查方式：8 个并行子智能体分模块只读代码审查，主审复核 P0/P1 关键链路并实际运行 Gradle 验证  
> 审查日期：2026-12-16

## 一、总体结论

**当前代码不建议直接用于正式真实值守验收。** 本地规则/AI 决策、闹钟执行、会话停顿清理、Settings 授权与睡前检查等安全关键环仍存在可静态确认的 P0/P1 缺陷；现有 170 项 JVM 单测全部通过，但没有 Android 组件/UI/Room 真迁移测试，无法覆盖这些时序与系统交互问题。

最需要先处理的风险：

1. **稍后提醒基本失效（P0）**：贪睡复用同一 planId/revision 的停止 token，下一次响铃会被 Service 自己静音，计划停在 `FIRING`；调度失败也被忽略。
2. **高风险保护逻辑反向撤销闹钟（P0）**：模糊取消只改事件状态，却保留 AI 的降级风险/无截止时间，再用它重算并取消原高风险计划。
3. **闹钟/会话一致性缺少最终防线（P1）**：过期计划仍可响铃、计划 claim `FIRING` 后取消不再覆盖、Service 不二次查库、Outbox 并发覆盖 `CANCELLED`、start/extend/end 只锁了结束路径、进程死亡不恢复 `STARTING/ENDING`。
4. **勿扰规则可污染或残留（P1）**：诊断测试与活动会话共用唯一 DND 规则，测试停止后规则易遗留，甚至误删活动会话 DND；部分失败无补偿，禁用失败仍把会话标 `COMPLETED`。
5. **隐私/授权边界不统一（P1）**：清空/保留漏多张含明文事件摘要的表；锁屏公共通知绕过隐藏开关；AI 设置自动把草稿 Key 发往 Base URL/新服务商；历史回放绕过会话级云端禁止名单；默认在非休息时段也保存通知正文。

## 二、实际验证结果

- JDK：默认环境为 JDK 11（AGP 8.9.2 要求 JDK 17）；使用本机 Microsoft OpenJDK 17.0.11.9 直接启动 Gradle Wrapper。
- `testDebugUnitTest`：**通过** — 32 个套件、170 项测试，0 失败、0 错误、0 跳过。
- `assembleDebug`：**通过** — `BUILD SUCCESSFUL in 4m 22s`，Debug APK 约 21 MB。
- `lintDebug`：**通过** — 0 errors，92 warnings（GradleDependency 54、UseKtx 18、ModifierParameter 8 等）。
- 仪器测试/真机测试/正式发布构建：**本次未执行**；仓库没有 `app/src/androidTest` 用例。所有审查发现除 Gradle 结果和子智能体内存 SQLite 迁移结构核对外，都是静态代码结论，未做设备复现。
- 说明：主审在 21:52–21:56 完成上述验证后，工作区在 22:17–22:22 出现并行代码修改（8 个生产文件与若干单测，另有外部 Gradle 构建同时运行）；主审复核了关键 P0/P1 结论在修改后仍成立，但部分行号可能轻微偏移。之后重跑单测时与外部构建并发冲突，`compileDebugUnitTestKotlin` 出现大量 `Unresolved reference`，并伴随 “Detected multiple Kotlin daemon sessions” 提示，不能据此判定为代码回归；最新并发修改后的最终树需另行完整复跑。细节见 [`09-verification-baseline.md`](./09-verification-baseline.md)。
- 完整命令、套件分布和覆盖缺口见 [`09-verification-baseline.md`](./09-verification-baseline.md)。

## 三、主审归并后的优先问题清单（已去重）

严重度定义：**P0** 阻断发布/核心安全闭环必然或高概率失效；**P1** 高风险功能、隐私/权限、数据一致性或可恢复性问题；**P2** 中风险缺陷/体验或可测试性问题；**P3** 低风险/发布收敛项。模块文件保留各子审查的原始分级与细节，本总览为主审核对后的归并视角。

### P0（立即修复，阻断真实值守发布）

1. **P0-01 稍后提醒无声，计划滞留 `FIRING`** — `RingingActivity.kt:381-395` 先 `AlarmRingingService.stop()` 把 `${planId}:${revision}` 写入 `lastStoppedToken`，再用同一 ID/revision 重排；下次 Service `onStartCommand` 命中 `token == lastStoppedToken` 直接返回，声音/通知/界面都没有，且 Receiver 不会进入降级播放。`flushPending()` 错误被忽略，调度失败也会关掉当前响铃。详见 `03-alarm-dnd-session.md` ALM-01 / `07-ui-settings-ringing.md` SET-01。
2. **P0-02 模糊取消保护反转，撤销原高风险闹钟** — `EventAggregationEngine.kt:205-229,296-337`、`MessageAnalysisPipeline.kt:463-482,536-548`、`RestSessionManager.kt:249-264`：AI 对既有 HIGH/CRITICAL 事件返回 `CANCELLED/RESOLVED` 且触发模糊取消守卫（低置信、有 uncertainty、含糊词、且 `matchedEventId` 指向该既有事件）时，只把状态改 `UPDATED`，仍保留 AI 的低风险/`CAN_WAIT`/空截止时间；计算器因此给出 `DEFER/IGNORE`，pipeline 覆盖原事件并用旧回调取消原计划，与“保留原高风险计划等待确认”完全相反。详见 `02-analysis-ai-decision.md` AI-01。

### P1（高风险，建议在下一轮迭代前修复）

1. **P1-01 AI 兜底/校验失败覆盖已匹配高风险事件并取消计划** — `LocalFallbackAnalyzer` 永远无截止时间且多为低风险，`EventMatcher` 在 fallback 模式按 bigram/唯一事件更新词绑定旧事件；原截止/风险被覆盖，计划被 `DEFER/IGNORE` 撤销。见 AI-02（`02-analysis-ai-decision.md`）。
2. **P1-02 紧急一致性守卫漏掉 `urgency=UNKNOWN`** — 明确求救/着火/医院等信号，当 AI 返回 `requiresUser=YES`+中低风险+`UNKNOWN` 时不被升级，计算器落 `IGNORE_TO_SUMMARY`。见 AI-03。
3. **P1-03 模型输出严格 Schema 校验缺失** — `Json` 宽松、决策模型大量默认值、验证器不查 required/additionalProperties；缺 `completionDeadlineAt/evidenceIds` 等字段的畸形输出可判 `VALID`（且验证器不要求需介入时证据非空）；Schema 文档与真实模型字段脱节。见 AI-04。
4. **P1-04 过期计划仍可响铃** — `AlarmTriggerReceiver.verifyAndFirePlan` 只拦提前触发，没有迟到上限；仅启动对账会把超 5 分钟计划置 `EXPIRED`。系统延迟/时钟前跳/未及时对账时，过期计划可被 session/event 校验通过并响铃。见 ALM-02。
5. **P1-05 计划 claim `FIRING` 后取消盲区，Service 不二次查库** — 取消查询只含 `PENDING/SCHEDULED`，claim 后结束会话/可信取消找不到该计划；RingingService 直接播放，可能给已结束/已取消事项响铃。见 ALM-03。
6. **P1-06 会话状态转换并发与崩溃恢复缺失** — `sessionTransitionMutex` 只包 `endActiveSessionAndReturnId`；`ENDING` 不在 active 查询中，新会话可启动并复用同一 DND ruleId，随后旧结束流程把它删掉；`extend` 可把已结束会话写回 ACTIVE；进程死于 `STARTING/ENDING` 后启动对账不推进也不回滚，DND 残留、会话卡死、STARTING 的闹钟会被判 stale 忽略。见 ALM-04、ALM-05。
7. **P1-07 Outbox 并发 flush 用旧整行快照覆盖 `CANCELLED`** — 延长/结束会话的 cancel 与旧 schedule 的 flush 交错时，旧计划可被重新 `SCHEDULED` 并重新上膛 AlarmManager，原结束时间到点仍响。见 ALM-06。
8. **P1-08 DND 规则生命周期失败无补偿，诊断测试干扰活动会话** — `enable` 部分失败不 remove、`disable` 在无权限时仍删除本地 ruleId 造成无主规则；启动/结束/降级忽略 disable/enable 结果，结束失败仍 `COMPLETED`；诊断“真实勿扰测试”共用 `KEY_RULE_ID`，能把活动会话规则改为 `probe-test`、点“停止/退勿扰”误删活动会话规则、忽略闹钟调度失败、滑停测试响铃后 DND 残留。见 ALM-07、ALM-10、UIH-02。
9. **P1-09 连续/重叠闹钟状态机错误** — 单服务只维护一个 `activeAlarmToken`/播放器，重叠事件覆盖前一个计划，旧计划停在 `FIRING` 且无补响/确认；`RingingActivity` 为 `singleTop`，`onNewIntent` 只 `setIntent` 不刷新 Compose 状态，第二个闹钟仍显示旧标题/原因，停止只更新旧 planId 却停掉当前服务。见 ALM-11、ALM-12、SET-07。
10. **P1-10 锁屏隐私保护被公共通知与标题绕过** — 开启隐藏详情后仅替换 Activity 的 `reason`；顶部 `title` 仍明文，“轻点查看详情”无需解锁；FGS 通知与渠道始终 `VISIBILITY_PUBLIC`，锁屏/通知栏直接显示完整 `title/reason`。见 SET-02。
11. **P1-11 “清空全部本地业务数据”与自动保留遗漏明文衍生数据** — 清空后仍留 `rest_sessions.watchIntentSnapshot`、`wake_plans.title/reason`、`outbox_operations`、`alarm_execution_records`、SharedPreferences 反馈标题/备注、`persistent_followups` 明文摘要；不结束活动会话、不取消 AlarmManager 计划；自动保留也漏这些表且仅在冷启动/手动保存时运行。见 CAP-03、PER-03/04、SET-06/09。
12. **P1-12 AI 设置自动外发草稿 Key，切换服务商可把旧 Key 带给新地址** — 输入/粘贴 ≥16 字符后 900ms 自动调用 `/models`，不点保存也联网，与“未开启发送许可不发起网络请求”的说明矛盾；`baseUrl` 随预设变化时 effect 再触发，把草稿中的原服务商 Key 发往新服务商。见 SET-04。
13. **P1-13 云端 AI 权限边界未在统一出口强制** — 历史回放硬编码 `allowCloudAi=true`，绕过会话级 `aiBlockedConversationIds` 将原文上传（AI-08/SET-03）；云端许可布尔值不绑定 Base URL，改地址沿用旧授权（PER-09）；关闭“日程参与 AI”后仍把工作日、起床时间、洗漱/通勤字段随 `userContext` 上传（AI-07）。
14. **P1-14 未确认的 `INFERRED` 发信人可命中个人级 `NEVER_WAKE`** — 解析器只拦 `senderConfidence==UNKNOWN`，微信/QQ 昵称发信人为 `INFERRED` 且用户未确认，规则页可直接选并保存个人硬静默；同群改同名即复用 senderId，违反 AGENTS 身份规则。见 AI-09、UIH-03。
15. **P1-15 `ALWAYS_WAKE/NEVER_WAKE` 硬规则永不匹配既有事件** — 本地硬规则固定返回 `matchedEventId=null`、`VALID`，pipeline 因 `isFallback=false` 不兜底匹配：`NEVER_WAKE` 下旧事件及旧计划仍有效，后续“取消”不会撤销；`ALWAYS_WAKE` 下取消消息反而新建立即唤醒事件。见 AI-06。
16. **P1-16 微信/QQ 解析器歧义分类破坏会话与发信人** — 正文出现“小程序/公众号/服务通知”等词即改判小程序/公众号；私聊正文“老师：…/提醒：…”被当群聊并拆掉前缀，改变 `conversationKey` 使会话级规则失效。见 CAP-01、CAP-02。
17. **P1-17 隐私默认与首帧默认值竞态** — 全新安装默认 `captureOnlyDuringRest=false`，非休息时段也落库正文，与产品“默认仅休息期间保存正文”矛盾（PER-01）；`NotificationIngestorImpl` 初始 `AppSettings()` 在冷启动 DataStore 回读前可忽略用户已关闭的监听/仅休息采集（CAP-04）；设置/首页子页的默认值水合问题另见 P1-22 与 UIH-06。
18. **P1-18 首页把已降级的真实值守显示为绿色“守护中/真实值守”** — `DEGRADED` 已解除 DND，但首页标题、主卡、底栏绿点仍正常态，降级原因要点开实况才见，形成虚假安全感。见 UIH-01。
19. **P1-19 睡前检查已确认事项被静默清空/丢失** — 重开面板默认落“睡前交代”，事项页未组合则 `visibleItems` 为空，点击完成用空列表覆盖父层已确认项；切换时间窗/加载态也只提交当前可见的选中项。见 UIH-05、SET-10。
20. **P1-20 枕边报“标记处理/恢复待处理”直接改写事件生命周期** — `handledEventIds` 包含 `RESOLVED/CANCELLED`，点击“已标记处理”会把 CANCELLED 写 OPEN（复活），反向写 RESOLVED；取消语义永久被破坏。见 REP-01。
21. **P1-21 枕边报 Validator 可被绕过并丢失高风险事实** — 文章只引用已取消事件证据、不填 `eventIds` 可绕过取消/截止绑定（BRI-01）；AI 只输出普通短讯即可让本地高风险头条/`urgentAlert` 消失（BRI-02）；同一事件多处输出复用 `articleId`，可触发 Compose 重复 key 与收藏串稿（BRI-03）。
22. **P1-22 设置子页默认值首帧水合覆盖真实配置** — AI/缓冲/隐私等子页用 `collectAsState(initial=AppSettings())`，在 DataStore 回读前 `LaunchedEffect` 就可能置 `hydrated=true`；保存时整组写回默认 Base URL/模型/许可/超时/单价/缓冲/保留天数，甚至让旧加密 Key 搭配被改回默认的 Base URL。见 SET-05（`07-ui-settings-ringing.md`）。

### P2（重要中风险，按主题归并）

1. **数据入库与清理可靠性**：通知跨 5 表写入无事务、异常被吞且不记缺口（PER-05、CAP-12）；清空不排空在途队列，数据可能复活（CAP-05、PER-06）；去重指纹混 2 秒桶导致同文真实消息误删/延迟重发重复（CAP-08）；已确认同名会话合并（CAP-07、PER-02）；收藏/已读整行 read-modify-write 并发回退（PER-11）；`LocalCipher` 失败返回空串（CAP-11、PER-07）。
2. **AI 分析一致性与证据链**：stale 提交只丢结果不重跑/不记缺口（AI-05）；空会话 `sessionId=null` 任务可能被新会话收养（AI-11）；上下文不按时间排序、字符超限先删 pinned、AI 证据关系不落库（AI-14、AI-12）；本地兜底在整段上下文里搜紧急词导致旧消息持续误唤醒（AI-13）；AI 预算并发超发、各自超时/序列化失败重试放大延迟（见 `02-analysis-ai-decision.md` 的“其他范围与未覆盖项”）。按会话硬规则与回放等作为隐私边界见 P1-13。
3. **枕边报事实/计数/并发**：正常结束闹钟被计为提前唤醒（BRI-05）；地点“改为”误报改期（BRI-06）；安全/诚实/schema 校验不完整（BRI-07）；12 条 AI 短讯挤掉本地受限会话短讯（BRI-08）；删除与迟到 AI 完成竞态复活、并发重生成共用 revision（BRI-09）；未分析消息计数错误（BRI-10）；持续关注误匹配/重复/来源丢失（BRI-11、PER-08）；终态关注不清理（BRI-12）。
4. **设置/首页/规则界面状态**：首页偏好默认值水合与 `ON_RESUME` 旧闭包覆盖健康结果（UIH-06/07）；规则“+”触发器不复位自动弹新建面板（UIH-09）；未确认“结束并查看简报”单击即结束无确认（UIH-10）；规则预览永远不能选发信人、只看前 4 会话与最后一条 trace（UIH-11）；睡前检查本地新识别“标已处理”是空操作（UIH-08）；模板/历史提示等说明问题。
5. **核验/通知/系统权限**：两个“已听到”可直接点击并写核验，缺测试凭据（UIH-04，主审校准为 P2）；API 33+ 只查运行时通知权限，未查应用通知总开关（ALM-09）；“已连接”仅配置非空即置位、测试连接只判 HTTP 2xx（SET-08）；诊断采样实际存全文、关闭不清空且说明只称标题/可见性（CAP-09）；主界面未防最近任务截图（UIH-12）；脱敏可被分隔符/URL 形式绕过，`STRICT` 未匿名化正文已知名称（CAP-10）。
6. **枕边报页面状态/可访问性**：目标期刊失效回退显示别的刊、旧审计页拿最近 20 会话充数（REP-02）；详情弹层跨会话保留并写错新刊（REP-03）；Activity 重建丢子页/筛选/详情/预览（REP-04）；审计页只按 `.size` 刷新（REP-05）；大字体/窄屏/横屏截断，About 不能滚动（REP-06、SET-12）；触控目标远小于 48dp（REP-07）；`IosSwitch` 无开关语义（SET-11）；归档搜索逐键主线程全量扫描（REP-10）。
7. **验证与发布收敛**：无 Android 组件/Compose/UI 自动化测试，TOC 测试未断言 itemIndex（REP-08）；迁移测试只读 JSON/源码、不执行 SQLite（REP-09、PER-10）；target/compile 仍为 35、release 未 minify、3 个未用依赖（REP-11）；README/真机清单仍写 Room v3、25 套件 130 项且链接偏出仓库（REP-12）。未跟踪的 `replay_pid62452.log`（约 1.3 MB）不应提交。

### P3 与其他改进项

- 历史回放/模拟器切换场次后旧结果未清空仍展示；轮播/日期滚轮范围与首页滑轨不一致；Android 13+ 通知权限永久拒绝后未引导系统设置；错误提示用蓝色成功胶囊；主界面无最近任务截图保护；`IcsScheduleImporter` 不支持 `COUNT/INTERVAL/EXDATE/RECURRENCE-ID/RDATE` 时静默导入为每周重复；`AlarmSoundPlayer`/构建等低风险项散见各模块报告。

## 四、建议修复顺序

1. **立即（发布阻断）**：修复 P0-01 贪睡 token（并确保调度成功后才关闭当前响铃）与 P0-02 模糊取消保护（保留原事件事实与计划，不覆盖为降级定义）。补端到端假时钟/假调度回归。
2. **执行闭环**：建立唯一的计划/会话/DND 权威状态机：统一 start/extend/end/handleWakeAction/对账互斥或事务；触发前二次复核；取消覆盖 `FIRING`；过期上限；Outbox 条件更新+串行；恢复 `STARTING/ENDING`；DND 部分失败补偿与独立诊断测试规则；处理多计划重叠和 `onNewIntent` 刷新。
3. **AI 与分析一致性**：严格 Schema/缺字段/额外字段校验；保住既有高风险事件的风险/截止/计划，AI 失败只记待确认不降级；修 `UNKNOWN` 紧急守卫；硬规则也做事件匹配；提交冲突有界重跑或记缺口；收紧证据白名单/关系与上下文排序；统一云端出口的授权/会话屏蔽/日程字段控制。
4. **隐私与数据生命周期**：默认仅休息期采集并等真实设置加载；统一清空/保留服务覆盖所有含明文衍生文本的表、停止活动会话/闹钟/DND；把云端授权绑定 endpoint 并修复 AI Key 自动外发；锁屏隐藏覆盖通知与标题；脱敏归一化及 STRICT 正文匿名化。
5. **解析器与简报/界面**：用标题/模板而非任意正文判官方/小程序，取消单凭冒号判群聊；修已确认同名会话合并；简报 Validator 绑定事件-证据、保留高风险头条、去重 articleId、修正常结束计数/改期/保留优先；修复“已处理”对事件状态的覆写、睡前检查已选项丢失、设置水合和首页降级展示；再处理大字体/触控/无障碍与发布配置。
6. **测试与交付**：引入 Room `MigrationTestHelper`/Robolectric 与 Compose UI/仪器测试，逐条覆盖上述 P0/P1；同步 README/真机清单；发布前开启 R8、更新 targetSdk 并移除未用依赖。

## 五、模块报告索引

| 文件 | 内容 |
|---|---|
| [`01-notification-capture-privacy.md`](./01-notification-capture-privacy.md) | 通知监听、微信/QQ 解析、去重、脱敏、加密、诊断导出、数据清理 |
| [`02-analysis-ai-decision.md`](./02-analysis-ai-decision.md) | AI Provider、Prompt 边界、Schema/证据校验、策略解析、事件聚合、兜底、上下文与回放 |
| [`03-alarm-dnd-session.md`](./03-alarm-dnd-session.md) | 闹钟注册/触发/响铃/贪睡、Outbox、DND、会话状态机、权限就绪与恢复 |
| [`04-briefing-domain-data.md`](./04-briefing-domain-data.md) | 枕边报生成器、Validator、事实进展、持续关注、生成管理、Room 事务与并发 |
| [`05-persistence-settings.md`](./05-persistence-settings.md) | Room 表/DAO/迁移、默认设置、加密、保留清理、入库事务、收藏并发 |
| [`06-ui-shell-home-inbox-policy-diagnostics.md`](./06-ui-shell-home-inbox-policy-diagnostics.md) | 主壳、首页状态、睡前检查、消息/规则/诊断界面与无障碍 |
| [`07-ui-settings-ringing.md`](./07-ui-settings-ringing.md) | 设置子页、AI 配置/授权、历史回放、响铃页与贪睡 UI |
| [`08-ui-report-quality-release.md`](./08-ui-report-quality-release.md) | 枕边报界面/导航/触控、测试质量、构建发布与文档一致性 |
| [`09-verification-baseline.md`](./09-verification-baseline.md) | JDK/构建/单测/Lint 实测记录、套件分布和未覆盖范围 |

## 六、审查边界声明

- 8 个子智能体均按只读约束执行；主审只新增本目录审查文档，未修改业务代码、依赖或测试，也未覆盖工作区既有未提交改动。
- 工作区存在并行开发修改：本报告固定于上述审查快照，行号与文件状态若与后续最新代码不一致，以快照时间和结论证据为准；建议提交前在稳定工作区复跑测试并更新对应条目。
- 所列问题基于当前工作区静态代码与现有测试事实；并发、时序、Compose 布局与厂商 ROM 行为未在本次审查中动态复现，报告已逐条注明置信度。
- Gradle 单测/构建/Lint 通过只能说明当前基线的 JVM 测试与静态检查通过，不能抵消上述 P0/P1；历史真机记录不等同于本轮验证。
