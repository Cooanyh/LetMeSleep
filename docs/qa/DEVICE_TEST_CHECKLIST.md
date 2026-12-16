# LetMeSleep MVP 真机与稳定性测试清单（T0–T4）

- 版本：v0.2.0-mvp
- 目标测试机：**vivo V2309A (`PD2309`)**，序列号 `10AE461CPJ0062Y`，系统 **Android 17 (API 37)**
- 本地构建与单测状态：已通过 `assembleDebug`、`testDebugUnitTest`（25 套件 130 项全通过）、`lintDebug`（0 错误，87 警告），Room v3 非破坏性迁移已就绪
- 统一状态枚举：`PASS` / `PARTIAL` / `FAIL` / `BLOCKED` / `NOT EXECUTED`

> **诚实原则**：本清单严格区分 `PASS`、`PARTIAL`、`FAIL`、`BLOCKED` 与 `NOT EXECUTED`。未经过真机实际触发与核验的项，绝不标注为 `PASS`。此前发生过的非正式夜间使用观察仅作问题发现来源，不代替正式 8 小时稳定性验收。

---

## 1. T0 目标手机权限与锁屏响铃探针实测记录（2026-12-15）

### 1.1 权限状态实测
- **通知访问 (NLS)**：已授权并成功绑定（`dumpsys notification` 确认 `LetMeSleepNotificationListenerService` 已连接 `user 0`）。
- **POST_NOTIFICATIONS**：`granted=true`。
- **精确闹钟 (SCHEDULE_EXACT_ALARM)**：`appops` 为 `allow`。
- **全屏提醒 (USE_FULL_SCREEN_INTENT)**：`granted=true`。
- **勿扰策略访问 (ACCESS_NOTIFICATION_POLICY)**：`granted=true`。
- **闹钟通知渠道 (`letmesleep_alarm_urgent`)**：已创建，`mImportance=4`（HIGH），`usage=USAGE_ALARM`，但 **vivo 系统实测 `mBypassDnd=false`**（系统未默认允许渠道绕过勿扰，需用户在渠道设置中手动开启或实测注意）。

### 1.2 10 秒锁屏测试闹钟实测
- **触发流程**：在诊断页点击「10秒后测试闹钟」→ `dumpsys alarm` 确认已注册 `*walarm*:com.letmesleep.app.action.TRIGGER_TEST_ALARM` (`RTC_WAKEUP`, `setAlarmClock`) → 立即熄屏锁屏 (`mWakefulness=Asleep`) → 等待 13 秒。
- **实测结果**：
  - ✅ **AlarmManager 准时唤醒**：`dumpsys alarm` 记录 `1 wakeups: *walarm*:com.letmesleep.app.action.TRIGGER_TEST_ALARM`，广播在锁屏状态下准时投递。
  - ⚠️ **ROM 锁屏全屏弹窗受限（真实阻塞发现）**：13 秒后检查 `dumpsys power` 仍为 `mWakefulness=Asleep`，`ResumedActivity` 仍停留在 `MainActivity`，`RingingActivity` 未自动亮屏弹出（Android 14+ 后台启动 Activity 限制 + vivo OriginOS 默认拦截未授予「锁屏显示 / 后台弹出界面」的全屏闹钟弹窗）。
- **结论**：T0 证明精确闹钟唤醒链路通畅，但 **vivo V2309A (Android 17) 在未手动开启系统「锁屏显示 / 后台弹出界面」且渠道 `mBypassDnd=false` 的情况下，锁屏全屏响铃弹窗不可靠**，需在真机设置中补开 ROM 权限后复测。

---

## 2. T1 微信 / QQ 四类样本真机实测记录（2026-12-15）

通过 `adb exec-out run-as com.letmesleep.app` 脱敏聚合统计设备 Room 数据库（不导出任何原文、昵称或密钥）：

| 样本类别 | 包名 / 解析器 | 实测捕获条数 | 内容可见性 (`visibility`) | 身份置信度 (`identityConfidence`) | 状态 |
|---|---|---:|---|---|---|
| **微信私聊** | `com.tencent.mm` (`wechat-v1`) | **8**（含3个会话） | `FULL` (8) | `INFERRED` (3 个会话, 3 个发信人别名, `userConfirmed=0`) | **✅ 已实测** |
| **微信群聊** | `com.tencent.mm` (`wechat-v1`) | 0（见下方解析说明） | — | — | **⚠️ 部分发现 / 待复测**：用户发送后总数增至 8 条 / 3 会话，但单条未折叠微信群消息在系统未提供 `[N条]` 与 `EXTRA_CONVERSATION_TITLE` 时被归类为 `PRIVATE` |
| **QQ 私聊** | `com.tencent.mobileqq` (`qq-v1`) | 0 | — | — | **待实测 / 未捕获**：用户发送后 `notification_records` 仍无 `com.tencent.mobileqq` 记录（需核查 vivo 上 QQ 系统通知开关或后台限制） |
| **QQ 群聊** | `com.tencent.mobileqq` (`qq-v1`) | 0 | — | — | **待实测 / 未捕获**：同上，`com.tencent.mobileqq` 捕获数为 0 |

- **采集缺口 (`coverage_gaps`)**：`0` 条。
- **已验证会话记录 (`rest_sessions`)**：`NAP + SHADOW + COMPLETED` (1 次)、`NIGHT + SHADOW + ACTIVE` (1 次)。

---

## 3. T3–T4 稳定性与异常降级测试矩阵

| 测试项 | 预期行为 | 当前状态 |
|---|---|---|
| 锁屏 & Doze 定时唤醒 | `setAlarmClock` 准时触发 `RingingActivity` | **PARTIAL**：`AlarmManager` 准时唤醒且 5m+ 小憩响铃曾通过一次；部分场景与 ROM 锁屏弹窗仍需结合最新构建复测 |
| 后续可信消息改期/取消事件 | 新 revision 替换旧 `WakePlan`，旧闹钟不响 | **NOT EXECUTED**（单元测试通过；真机未执行） |
| 夜间睡眠 & 30 分钟小憩闭环 | 启动自有 `AutomaticZenRule`，结束时自动撤销并生成简报 | **PARTIAL**：影子模式及短时小憩跑通；30 分钟小憩及真实勿扰 60 分钟未执行 |
| 通知监听权限被撤销/服务断开 | 会话转 `DEGRADED`，自动关闭自有勿扰规则，写入 `CoverageGap` | **PASS**（已实测 `disallow_listener`：转 `DEGRADED`、退出 `ZEN_MODE_OFF`、写入 `coverage_gaps`） |
| 精确闹钟权限运行中被撤销 | Outbox 记录失败并标记会话 `DEGRADED` | **NOT EXECUTED**（代码已接线；真机未执行） |
| AI 断网 / 超时 / HTTP 429 | 降级至 `LocalFallbackAnalyzer`，不静默丢消息 | **NOT EXECUTED**（单元测试通过；真机未执行） |
| 手机重启 / 时区变更 / 系统时间变更 | `BootReconcileReceiver` 触发 `reconcileActiveSession` | **NOT EXECUTED**（代码已接线；真机未执行） |
| vivo OriginOS 后台与锁屏弹窗限制 | 记录渠道 `mBypassDnd=false` 及「锁屏显示/后台弹出界面」依赖 | **PARTIAL**（已实测定位阻塞并支持一键跳转配置，持续受 OEM 策略影响） |

---

## 4. P0 修复后真机复测记录（2026-12-16 00:20）

- **安装与启动**：`adb -s 10AE461CPJ0062Y install -r app-debug.apk` 成功（`Success`），`MainActivity` 正常启动。
- **通知监听服务 (NLS)**：`dumpsys notification` 确认 `LetMeSleepNotificationListenerService` 已授权并绑定 `user 0`。
- **精确闹钟与通知渠道**：`SCHEDULE_EXACT_ALARM` 为 `allow`；`letmesleep_alarm_urgent` 为 `mImportance=4`，`mBypassDnd=false`（vivo 系统上已有渠道需用户在渠道设置中手动开启「勿扰时允许打扰」）。
- **全屏弹窗 / 后台弹出权限观察**：`appops` 显示 `USE_FULL_SCREEN_INTENT` 为 `default`（曾有系统拒绝记录），`SYSTEM_ALERT_WINDOW` 为 `default`，需在 vivo 应用信息页开启「锁屏显示 / 后台弹出界面」后复测。
- **历史真实勿扰根因确认**：`dumpsys notification` 历史日志显示旧版 `addAutomaticZenRule` 创建的规则 `state=STATE_FALSE`、`set_zen_mode: off`；新版已补全 `setAutomaticZenRuleState(..., STATE_TRUE/FALSE)` 与 `ZenPolicy.allowAlarms(true)`，**待用户点击「真实勿扰下10秒响铃测试」真机复测**。
- **脱敏数据库聚合状态**：
  - `notification_records`：`com.tencent.mm` 52 条（v1=10, v2=5, v3=37）、`com.tencent.mobileqq` 19 条（qq-v2=19）；新版 `wechat-v4` / `qq-v3` **待收到新微信/QQ 消息后复测**。
  - `conversations`：`QQ|GROUP|INFERRED|15`、`WECHAT|GROUP|INFERRED|6`、`WECHAT|MINI_PROGRAM|INFERRED|2`、`WECHAT|PRIVATE|INFERRED|4`。
  - `coverage_gaps`：0 条开放缺口；`rest_sessions`：最近 5 条均为 `COMPLETED|HEALTHY`。

---

## 5. 白天真机待验证清单（统一使用 PASS / PARTIAL / FAIL / BLOCKED / NOT EXECUTED）

> **说明**：受无声开发限制，本轮所有真机有声/勿扰/重启/迁移验证均安排至下一轮白天可执行真机验收时完成。

| # | 测试场景 | 前置条件 | 操作步骤 | 预期结果 | 实际结果 | 日志证据 | 状态 |
|---|---|---|---|---|---|---|---|
| 1 | 普通状态 60 秒熄屏测试 | 权限与核验就绪，关闭勿扰 | 设置 10s/60s 后闹钟并立即熄屏 | 准时亮屏响铃，音频 `USAGE_ALARM` 正常播放 | v3 新包实测「10秒后测试闹钟 + 立即熄屏」`PASS`（`Dozing -> Awake`，`RingingActivity` 锁屏弹出，`GAIN_TRANSIENT_EXCLUSIVE` + `USAGE_ALARM`，滑动停止无残留服务）；独立 60s 非勿扰计时待测 | `piid:3951`, `RingingActivity`, `AlarmRingingService` 退出 | PARTIAL |
| 2 | 普通状态 5 分钟熄屏测试 | 允许后台耗电，关闭勿扰 | 设置 5 分钟闹钟并熄屏进入轻度 Doze | 5 分钟后准时唤醒并响铃 | 历史 v2 版 5 分钟以上熄屏小憩触发响铃且无残留服务；最新版需复测确认 | `rest_sessions` `b7cbdbcd\|NAP\|REAL\|COMPLETED\|HEALTHY` | PARTIAL |
| 3 | 30 分钟小憩 | 开启真实值守，小憩 30 分钟 | 开始小憩并熄屏等待结束 | 30 分钟准时触发结束响铃并生成简报 | 已实测开启 30m 真实小憩（DND 生效 + `AlarmManager` 注册 `18:16:37` + 手动结束正常清理），但未完整等待 30 分钟到点响铃 | `rest_sessions` `e392df96` (`NAP\|REAL`) | NOT EXECUTED |
| 4 | 真实勿扰下 60 分钟值守 | 渠道 `mBypassDnd=true` 且已核验 | 开启真实勿扰值守并触发高危响铃 / 10s 勿扰探针 | 自有勿扰生效，紧急闹钟穿透勿扰 | 10s 真实勿扰探针 `PASS`（`ZEN_MODE_IMPORTANT_INTERRUPTIONS` 下锁屏亮屏弹出 `RingingActivity`、`USAGE_ALARM` 正常播放；附带发现：仅划掉 `RingingActivity` 时 `probe-test` 规则需点「停止/取消」才会关闭）；60 分钟连续值守待测 | `ZenRule` `cd6ce689...`, `piid:3991`, `RingingActivity` | PARTIAL |
| 5 | 微信私聊 | NLS 已连接，微信通知开启 | 由好友发送私聊通知 | 准确识别 `WECHAT/PRIVATE`，解密与策略命中正确 | 历史已捕获 `WECHAT\|PRIVATE` 7 个会话（`com.tencent.mm` 121 条），常规提醒 `IGNORE_TO_SUMMARY\|VALID` | `notification_records` + `conversations` + `decision_logs` | PASS |
| 6 | 微信群聊 | NLS 已连接，微信群通知开启 | 在微信群发送带发信人消息 | 准确识别 `WECHAT/GROUP` 与发信人别名 | 历史已捕获 `WECHAT\|GROUP` 9 个会话，常规群提醒未误唤醒 | `conversations` + `decision_logs` | PASS |
| 7 | QQ 私聊 | NLS 已连接，QQ 通知与锁屏开启 | 由好友发送 QQ 私聊通知 | 准确识别 `QQ/PRIVATE`，状态中心 QQ 计数增加 | 历史已捕获 `QQ\|PRIVATE` 2 个会话（`com.tencent.mobileqq` 23 条） | `notification_records` + `conversations` | PASS |
| 8 | QQ 群聊 | NLS 已连接，QQ 群通知开启 | 在 QQ 群发送消息 | 准确识别 `QQ/GROUP` 与发信人别名 | 历史已捕获 `QQ\|GROUP` 17 个会话，常规群提醒未误唤醒 | `conversations` + `decision_logs` | PASS |
| 9 | 不同群内发信人独立规则 | 同一发信人在群 A 设为 `ALWAYS_WAKE`，群 B 设为 `NEVER_WAKE` | 分别在群 A、群 B 触发发言 | 群 A 立即唤醒，群 B 仅入摘要，互不串群 | 未执行 | 待白天真机采集 | NOT EXECUTED |
| 10 | 同一群内多个事项并存 | 同一群聊存在活跃休息会话 | 先后发送事项 A/B/C 三条独立通知 | 各自生成独立 `eventId` 与闹钟计划，互不覆盖 | 未执行 | 待白天真机采集 | NOT EXECUTED |
| 11 | 消息改期后旧闹钟不响 | 已为事项 A 调度 07:00 闹钟 | 发送改期至 08:00 的新消息 | 旧 07:00 闹钟取消，07:00 不响，仅 08:00 响 | 未执行 | 待白天真机采集 | NOT EXECUTED |
| 12 | 任务取消后闹钟不响 | 已为事项 A 调度唤醒闹钟 | 发送明确取消通知 | 计划标记 `CANCELLED`，原定时间不响铃 | 未执行 | 待白天真机采集 | NOT EXECUTED |
| 13 | AI 断网、超时、错误返回 | 开启飞行模式或填错误地址 | 发送待分析消息 | 按指数退避重试后降级本地兜底，状态中心记录降级数 | 未执行 | 待白天真机采集 | NOT EXECUTED |
| 14 | 进程被系统回收后的恢复 | 存在活跃会话与待处理任务 | 活跃真实值守中模拟强杀进程（`kill -9`）后等待恢复 | `reconcile` 恢复有效计划、DND 与监听，且不重复记录 | **PASS**：`e392df96` 实测强杀 `PID 23717` 后系统拉起 `PID 7925`，`17:47:34` 自动重排 `TRIGGER_WAKE_PLAN`，会话仍 `ACTIVE`、单条 `SCHEDULED`/`REGISTERED` 无重复 | `dumpsys alarm` (`17:47:34.192`), `wake_plans` / `alarm_execution_records` | PASS |
| 15 | 手机重启后有效计划恢复 | 存在活跃真实值守会话与闹钟 | 重启手机并观察日志 | `BOOT_COMPLETED` 恢复自有勿扰与有效 `WakePlan` | 未执行 | 待白天真机采集 | NOT EXECUTED |
| 16a | 应用更新后监听恢复与数据库迁移 | 存在已授权 NLS 与旧版本数据库 | `adb install -r` 覆盖安装新版 APK | `MY_PACKAGE_REPLACED` 重连 NLS；Room v1→v2→v3 非破坏性迁移保留旧数据 | **PASS**：v2→v3 覆盖安装（包哈希 `e5c090fa...3c46` 一致），`PRAGMA user_version=3`，既有表记录完整保留并新增 `persistent_followups` 与 `(planId, revision)` 唯一索引，NLS `user 0` 在线 | `sqlite3` (`user_version=3`), `dumpsys notification` | PASS |
| 16b | 应用更新后活动会话闹钟重排恢复 | 存在活跃会话与待执行 `WakePlan` | 活跃会话期间 `adb install -r` 覆盖安装新版 APK | `reconcileActiveSession` 重新注册未过期计划且不重复响铃 | **PASS**：`e392df96` 活跃期间覆盖安装（`PID 8901`），`17:48:05` 自动重排 `TRIGGER_WAKE_PLAN` 至原定 `18:16:37`，`ZenRule` 保持 `STATE_TRUE`，NLS 重绑 `user 0`，无重复触发 | `dumpsys alarm` (`17:48:05.012`), `ZenRule` `bd8c0fcd`, `alarm_execution_records` (`REGISTERED`) | PASS |
| 17 | 通知监听中断后退出自有勿扰 | 真实值守中 | 会话期间禁用 NLS（`cmd notification disallow_listener`） | 会话立刻转 `DEGRADED`，退出自有勿扰，记录缺口 | **PASS**：`00d430a2` (`REAL\|ACTIVE`) 在禁用 NLS 后立即转 `DEGRADED`，`mZenMode` 从 `IMPORTANT_INTERRUPTIONS` 退出为 `ZEN_MODE_OFF`，`coverage_gaps` 写入断开记录并触发人工核验失效保护（已恢复权限） | `dumpsys notification` (`ZEN_MODE_OFF`), `coverage_gaps` `ec50e203` | PASS |
| 18 | 低电量和系统省电模式 | 手机开启省电模式 | 运行 30 分钟值守并触发闹钟 | 观察 `setAlarmClock` 准时性与 OEM 限制表现 | 未执行 | 待白天真机采集 | NOT EXECUTED |
| 19 | 正式整夜 8 小时真实稳定性测试 | 权限全就绪且人工核验通过 | 夜间 8 小时完整值守至晨间 | 闹钟准时、无内存泄漏、无丢监听、晨间简报完整 | 未执行（注：此前曾有一次非正式 8h 使用暴露 2 例误唤醒，不能替代正式 8h 验收） | 待白天/整夜正式采集 | NOT EXECUTED |
| 20 | 响铃结束不重弹 + 手动结束无残留 + 分析中清数据 | 触发响铃与 AI 分析中场景 | 滑动停止响铃；手动结束休息；AI 等待时清空数据 | 停止后不重弹；结束无残留计划；清数据不生成幽灵事件 | 滑动停止不重弹与手动结束清理 `PASS`（`e392df96` 手动结束后 `ZEN_MODE_OFF`、`wake_plans=CANCELLED`、`alarm_execution_records=CANCELLED\|计划已取消`）；分析等待时全清数据真机未测 | `alarm_execution_records`, `dumpsys notification/alarm` | PARTIAL |
| 21 | 睡前检查、跨天持续关注与历史回放 | 已有采集消息与已结束会话 | 首页运行「睡前检查」，加入持续关注；简报展开健康报告；设置页回放历史会话 | 检查未确认前不生成闹钟；回放不触发真响铃 | **PARTIAL**：睡前检查正确提示「仅休息期间采集通知」并零闹钟写入，持续关注写入 `persistent_followups`（测试后已清理），值守健康报告可展开，历史会话回放 12 项事件耗时/结果正常且 `ZEN_MODE_OFF`/零新建闹钟；「加入本次值守」确认进会话真机未测 | `persistent_followups`, UI dump (`12 项事件`) | PARTIAL |
