# 03 闹钟、勿扰、会话生命周期与可靠执行审查

## 审查范围

- `data/alarm/**`、`data/dnd/**`、`domain/scheduling/**`、`domain/session/**`、`domain/model/GuardReadinessEvaluator.kt`
- `data/session/RestSessionManager.kt`、`feature/ringing/RingingActivity.kt`、`LetMeSleepApp.kt`、相关 Room 表/DAX/迁移与测试
- `AndroidManifest.xml` 中 Receiver/Service/Activity 声明

## 发现

### ALM-01【P0】稍后提醒复用同一 token，下一次被 `lastStoppedToken` 静音；调度失败也被忽略

- **证据**：`feature/ringing/RingingActivity.kt:381-395`；`data/alarm/AlarmRingingService.kt:47-52,82-85,229-231,260-266`；`data/alarm/AlarmTriggerReceiver.kt:169-186`；`OutboxProcessor.kt:13-14`
- **触发与影响**：对允许贪睡的 `EVENT_WAKE` 点“稍后提醒”时先 `AlarmRingingService.stop()`，把 `${planId}:${revision}` 写入 `lastStoppedToken`；随后用同一 planId/revision 重新 enqueue。下一次触发时 Receiver 已把计划 claim 为 `FIRING`，`startForegroundService` 不抛异常，因此不会走 Receiver 的降级播放；Service 在 `onStartCommand` 命中 `token == lastStoppedToken` 后直接 `stopSelfResult` 返回，真正清除 token 的 82-85 行不可达。结果：稍后提醒无声、无通知、无全屏界面，计划停在 `FIRING`。此外 391 行忽略 `flushPending()` 错误，调度失败时也已停止响铃并关闭界面，用户误以为已成功稍后提醒。
- **建议**：每次重排生成新的触发代次/nonce 并随 Intent 携带，停止守卫只拦截旧代次；或贪睡生成新 planId/revision（保留父计划关联）。先确认调度成功再停当前响铃；补“响铃→贪睡→再次触发”回归。
- **置信度**：高，静态路径确定，无贪睡相关测试。

### ALM-02【P1】触发复核不防过期：超过容忍时间的 `SCHEDULED` 计划仍会响铃

- **证据**：`AlarmTriggerReceiver.kt:142-186`；`OutboxProcessor.kt:130-155`
- **触发与影响**：`verifyAndFirePlan` 只拦截提前 30 秒以上的触发，没有“过期上限”；只有启动/系统变更对账时才把超过 5 分钟的计划置 `EXPIRED`。若 AlarmManager 延迟交付、系统时间前跳，或对账未及时运行，已过目标数小时的计划仍能通过 session/event 校验并响铃，违反“过期计划不得响铃”。
- **建议**：触发入口与对账共用同一迟到上限常量；超限时原子置 `EXPIRED` 并记录原因，不启动响铃；补过期/时钟变化测试。
- **置信度**：高，静态确认。

### ALM-03【P1】计划 claim 为 `FIRING` 后取消查询不再覆盖它，RingingService 也不复核数据库

- **证据**：`data/db/Daos.kt:286-296`；`RestSessionManager.kt:201-205,249-258`；`AlarmTriggerReceiver.kt:168-186`；`AlarmRingingService.kt:28-112`
- **触发与影响**：`getActivePlansForSession/Event` 只查 `PENDING/SCHEDULED`，不含 `FIRING`。计划 claim 后到 Service 播放前，用户结束会话或可信新消息取消事件时，取消逻辑找不到该计划；Service 不读数据库直接起前台通知、播放并启动 Activity，可能给已结束会话/已取消事件响铃。`onNewIntent` 的旧计划界面问题会进一步放大。
- **建议**：取消查询/CAS 覆盖 `FIRING` 或引入取消 fencing token；Service 与 Activity 在播放/展示前事务重读计划 revision、session 状态、event 状态/revision；claim 与取消串行化。
- **置信度**：高，静态竞态确认（窗口窄）。

### ALM-04【P1】会话锁只保护结束路径；start/extend/end 并发可误关新会话 DND 或复活已结束会话

- **证据**：`RestSessionManager.kt:49-56,51-142,145-190,197-220`；`data/db/Daos.kt:16-20`
- **触发与影响**：`sessionTransitionMutex` 只包住 `endActiveSessionAndReturnId`。结束把旧会话写为 `ENDING` 后，`getActiveSession()` 已排除旧会话，此时 `startSession` 可创建新 REAL 会话并 `enableOwnRule`（复用同一 `KEY_RULE_ID`）；旧结束流程随后 `disableOwnRule()` 会把新会话的规则删掉，旧会话标 COMPLETED，新会话 ACTIVE 但无 DND。`extendActiveSession` 用旧快照 `upsert` 可把 ENDING/COMPLETED 写回 ACTIVE 并重排结束闹钟。两次并发 `startSession` 也会创建两个会话/结束计划。
- **建议**：start/extend/end/handleWakeAction/对账统一互斥或数据库事务；状态流转用条件 UPDATE/CAS；清理完成前 `ENDING` 仍阻止新会话；DND 操作按 ownership/sessionId 校验。
- **置信度**：高，静态并发分析确认。

### ALM-05【P1】进程死亡/重启不恢复 `STARTING`/`ENDING`：DND 泄漏、会话卡死或计划被忽略

- **证据**：`RestSessionManager.kt:105-142,197-220,325-374`；`Daos.kt:16-20`；`AlarmTriggerReceiver.kt:114-127`；`LetMeSleepApp.kt:33-44`
- **触发与影响**：
  - 写完 `STARTING` 后在启用 DND/调度/写回 `ACTIVE` 前进程死亡：重启时对账不推进也不回滚 STARTING；它不重建 DND，但该会话阻止新会话启动，且到点闹钟因 `verifyAndFirePlan` 不接受 STARTING 被直接忽略。
  - 写完 `ENDING` 后在取消计划/关 DND/标 COMPLETED 前死亡：重启时 `getActiveSession()` 返回 null，对账立即 return；没有代码继续关 DND、flush cancel outbox 或完成会话，自有 DND 可长期生效，旧会话永远停在 ENDING。
- **建议**：启动对账覆盖所有非终态：STARTING 重验后推进 ACTIVE 或回滚 FAILED；ENDING 幂等完成取消、关 DND、写 COMPLETED/触发结束回调；没有 active 会话时也处理孤儿 DND 与 pending outbox。
- **置信度**：高，静态生命周期路径确认。

### ALM-06【P1】Outbox `flushPending` 无互斥且整行 REPLACE 覆盖旧快照，已取消的旧结束计划可能重新上膛

- **证据**：`OutboxProcessor.kt:13-45,47-125`；`Daos.kt:277-281`；`RestSessionManager.kt:162-184`
- **触发与影响**：线程 A flush 旧的 SESSION_END `SCHEDULE`，已读取 `plan=PENDING/SCHEDULED`；线程 B（延长会话/结束）`enqueueCancel(old)` 将计划置 `CANCELLED` 并取消成功，再安排新计划；A 继续调用 `schedule(old)` 并 `upsertPlan(plan.copy(state="SCHEDULED"))` 整行覆盖 CANCELLED，旧闹钟在 DB 和 AlarmManager 双方复活。会话仍 ACTIVE 且 SESSION_END 不校验 event，原时间到点会按旧计划响铃。失败/schedule 更新也有同类 stale overwrite。同样 `enqueueSchedule` 会把任何状态整行改为 PENDING，可能覆盖并发取消。
- **建议**：Outbox 加 Mutex 并事务化状态转换；调度前后条件读/条件 UPDATE，取消为终态不允许被旧 schedule 覆盖；每次入队携带 generation/targetAt，flush 发现版本已变则重读或丢弃。
- **置信度**：高，静态并发交错确认。

### ALM-07【P1】自有 DND 部分失败无补偿；调用方普遍忽略 `enable/disableOwnRule` 结果

- **证据**：`AppOwnedDndController.kt:59-78,101-135`；`RestSessionManager.kt:107-113,133-136,197-215,307-312,364-367`
- **触发与影响**：
  - `addAutomaticZenRule` 成功并写 key 后，`setAutomaticZenRuleState` 抛错只返回 Failure，不删除已建规则；`startSession` 收到 Failure 只标记 FAILED，不调用 `disableOwnRule` 回滚；更新部分成功同理，自有 DND 可能已生效。
  - `disableOwnRule` 在无策略访问权限时跳过系统 `removeAutomaticZenRule`，却照常删除本地 `KEY_RULE_ID` 并返回 Success；规则成为无主项，后续恢复权限也无法管理。
  - 调度失败回滚、结束会话、降级、启动重建均忽略 disable/enable 结果；结束路径禁用失败仍标 COMPLETED 并返回成功，不显示恢复提示。
- **建议**：enable 按阶段回滚（新建失败则 remove，更新失败则恢复旧规则/禁用）；disable 失败保留 ruleId 标记待清理并返回 Failure；所有调用方检查结果，结束/降级清理失败保持 DEGRADED/FAILED 并持久待重试。
- **置信度**：高，平台是否继续静音取决于失败点/ROM。

### ALM-08【P1】过期的 `handleWakeAction` 回调可取消更高 revision 的已调度计划

- **证据**：`RestSessionManager.kt:249-298`；`MessageAnalysisPipeline.kt:530-548`；`MessageAnalysisDispatcher.kt:237-258,261-267,320-331`
- **触发与影响**：`handleWakeAction` 只校验 session 状态，不校验传入 revision 是否为事件最新 revision。取消条件包含 `action == IGNORE_TO_SUMMARY || DEFER_TO_SESSION_END`；若旧 rev2 的 IGNORE/DEFER 回调晚于 rev3 的 SCHEDULE_WAKE 回调执行，`existingPlans` 已包含 rev3 计划，`old.revision(3) < revision(2)` 虽为 false，但 action 条件仍把它 `enqueueCancel`，随后旧回调也不建新计划，导致最新有效唤醒丢失。pipeline 回调发生在数据库事务提交之后；fast path 绕过 conversation lock，PreSleep 路径也可并发。
- **建议**：入口加锁并重读事件当前 revision/状态；若传入 revision 已过期直接丢弃；取消循环只允许取消 `old.revision < revision` 的计划；不要用旧回调的 action/exceeds 条件影响更高 revision 计划。
- **置信度**：中高，静态并发可达。

### ALM-09【P2】Android 13+ 通知就绪检查只查运行时权限，不查应用通知总开关

- **证据**：`data/diagnostics/PermissionDiagnostics.kt:123-137`；`GuardReadinessEvaluator.kt:66-68,85,140-141`
- **触发与影响**：API 33+ 仅检查 `POST_NOTIFICATIONS` 权限；用户授予后仍在系统设置关闭本应用全部通知时权限仍为 GRANTED，但 `areNotificationsEnabled()==false`。就绪评估可继续放行真实值守，而 FGS 通知、全屏提醒与通知栏停止入口可能无法显示。
- **建议**：API 33+ 同时要求运行时权限和 `NotificationManagerCompat.areNotificationsEnabled()`；纳入 blocking reason 与能力指纹。
- **置信度**：高，静态确认。

### ALM-10【P2】诊断“真实勿扰测试”覆盖/删除活动会话的共享 DND 规则、忽略调度失败，测试后 DND 易残留

- **证据**：`DiagnosticsScreen.kt:391-425`；`AppOwnedDndController.kt:59-65,125-130`；`RestSessionManager.kt:107-113`；`RingingActivity.kt:317-333`
- **触发与影响**：测试先 `enableOwnRule("probe-test")`，成功分支调用 `scheduleTestAlarm(10)` 却不检查返回；缺精确闹钟权限时仍提示成功并留下 DND。它复用同一个 `KEY_RULE_ID`，若已有 REAL 会话会把会话规则条件改为 probe-test；之后“停止 / 退勿扰”无参 `disableOwnRule()` 会删除活动会话的 DND。滑动停止测试响铃也不会关闭 probe DND，需返回诊断页手动停止。
- **建议**：测试 DND 与会话 DND 用独立 rule/ID（或活动会话期间禁用测试）；调度成功后再启用或失败立即回滚；测试闹钟停止时自动清理测试规则且不影响会话规则。
- **置信度**：高，控制流确定。

### ALM-11【P2】`singleTop` 的 RingingActivity 在 `onNewIntent` 不刷新 Compose 状态，连续闹钟操作指向旧计划

- **证据**：`AndroidManifest.xml:51-58`；`AlarmRingingService.kt:54-65`；`RingingActivity.kt:123-144,317-397,418-431`
- **触发与影响**：闹钟 A 的 RingingActivity 仍在栈顶时闹钟 B 触发，系统走 `onNewIntent`；它只 `setIntent` 和重设窗口属性，不更新 `planId/title/reason/latestSafeMillis/repeatCount/isEventWake` 等 `onCreate` 时捕获并被 Compose lambda 持有的值。界面仍显示 A，滑动停止只把 A 标 ACKNOWLEDGED 却停掉 B 的服务/声音，B 保持 FIRING 无确认；贪睡也操作 A。若是会话结束闹钟，结束提醒丢失。
- **建议**：把 intent 参数提升为可更新 Compose 状态，`onNewIntent` 同步更新或直接以新实例交付新 token；停止/贪睡前校验 token 与当前活动计划。
- **置信度**：高，静态生命周期推断。

### ALM-12【P1】多个事件闹钟重叠时只有一个活动 token/播放器，前一个计划被覆盖后无人收尾

- **证据**：`AlarmRingingService.kt:38-112`；`RestSessionManager.kt:266-291`（不同 eventId 各自建立 SCHEDULE 计划）；`RingingActivity.kt:317-355`
- **触发与影响**：事件 A 与 B 的计划时间相近/重叠时，B 触发会把 `activeAlarmToken`、前台通知和共享 `AlarmSoundPlayer` 换成 B；A 计划已在数据库中为 `FIRING`，其声音被停止且没有补响或 ACK。用户停止 B 只更新 B，A 永远不会再被处理，也没有合并展示，违背“多事件可合并展示但不得把较早计划推迟/丢失”。
- **建议**：服务层增加按 token 的计划队列或明确合并协调；停止当前时恢复未确认的旧计划并保持其通知/响铃，或启动时先完成旧计划处理；补重叠触发测试。
- **置信度**：高，代码路径可确认。

## 整体风险与测试缺口

- 执行安全承诺不能只依赖 Receiver 的首次读取：claim 后取消、过期未拦截、Outbox stale overwrite、Service 不二次校验共同破坏“取消/过期计划绝不能响”。
- DND 与 Room/Outbox 没有原子性，恢复逻辑只覆盖 `ACTIVE`；部分失败和进程死亡会导致孤儿 DND 或无法恢复的会话。
- 现有闹钟/会话单测使用 Fake DAO/Scheduler，主要覆盖纯逻辑快乐路径；未覆盖真实 Receiver/Service/RingingActivity、Room 并发、进程死亡、DND 部分失败、贪睡 token、连续闹钟与多计划重叠。
