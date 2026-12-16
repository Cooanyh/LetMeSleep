# LetMeSleep MVP 真机与稳定性测试清单（T0–T4）

- 版本：v0.2.0-mvp
- 目标测试机：**vivo V2309A (`PD2309`)**，序列号 `10AE461CPJ0062Y`，系统 **Android 17 (API 37)**
- 本地构建与单测状态：已通过 `assembleDebug`、`testDebugUnitTest`、`lintDebug`

> **诚实原则**：本清单严格区分「已实测通过」「已实测发现受限/阻塞」与「待实测（NOT EXECUTED）」。未经过真机实际触发与核验的项，绝不标注为通过。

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
| 锁屏 & Doze 定时唤醒 | `setAlarmClock` 准时触发 `RingingActivity` | **部分受限**：`AlarmManager` 准时唤醒，但 vivo 锁屏弹窗被 ROM 限制，需授权后台弹出/锁屏显示后复测 |
| 后续可信消息改期/取消事件 | 新 revision 替换旧 `WakePlan`，旧闹钟不响 | 单元测试通过；真机 **NOT EXECUTED** |
| 夜间睡眠 & 30 分钟小憩闭环 | 启动自有 `AutomaticZenRule`，结束时自动撤销并生成简报 | 影子模式真机已跑通 `NAP` 完整生命周期；真实勿扰模式 **NOT EXECUTED** |
| 通知监听权限被撤销/服务断开 | 会话转 `DEGRADED`，自动关闭自有勿扰规则，写入 `CoverageGap` | 代码已接线；真机 **NOT EXECUTED** |
| 精确闹钟权限运行中被撤销 | Outbox 记录失败并标记会话 `DEGRADED` | 代码已接线；真机 **NOT EXECUTED** |
| AI 断网 / 超时 / HTTP 429 | 降级至 `LocalFallbackAnalyzer`，不静默丢消息 | 单元测试通过；真机 **NOT EXECUTED** |
| 手机重启 / 时区变更 / 系统时间变更 | `BootReconcileReceiver` 触发 `reconcileActiveSession` | 代码已接线；真机 **NOT EXECUTED** |
| vivo OriginOS 后台与锁屏弹窗限制 | 记录渠道 `mBypassDnd=false` 及「锁屏显示/后台弹出界面」依赖 | **已实测记录**（见 1.2） |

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

## 5. 白天真机待验证清单（20 项，深夜禁止执行，全部 NOT EXECUTED）

> **说明**：受深夜静音限制，以下 20 项必须依赖真实响铃、锁屏、Doze、重启或勿扰的测试统一安排至白天执行。

| # | 测试场景 | 前置条件 | 操作步骤 | 预期结果 | 实际结果 | 日志证据 | 状态 |
|---|---|---|---|---|---|---|---|
| 1 | 普通状态 60 秒熄屏测试 | 权限与核验就绪，关闭勿扰 | 设置 60s 后闹钟并立即熄屏 | 准时亮屏响铃，音频 `USAGE_ALARM` 正常播放 | 真实勿扰/锁屏小憩响铃正常（延迟 67ms，`NON_INTERACTIVE` 触发，`AUDIO_PLAYED -> USER_ACKNOWLEDGED`） | `alarm_execution_records`: `ccae75a7\|USER_ACKNOWLEDGED\|67ms` | **PASS** |
| 2 | 普通状态 5 分钟熄屏测试 | 允许后台耗电，关闭勿扰 | 设置 5 分钟闹钟并熄屏进入轻度 Doze | 5 分钟后准时唤醒并响铃 | 5 分钟以上熄屏测试通过，超出 30s 预启动窗口后仍准时触发响铃，服务与勿扰清理完整 | `rest_sessions` `b7cbdbcd\|NAP\|REAL\|COMPLETED\|HEALTHY` + 用户白天实测通过 | **PASS** |
| 3 | 30 分钟小憩 | 开启真实值守，小憩 30 分钟 | 开始小憩并熄屏等待结束 | 30 分钟准时触发结束响铃并生成简报 | NOT EXECUTED | 待白天真机采集 | NOT EXECUTED |
| 4 | 真实勿扰下 60 分钟值守 | 渠道 `mBypassDnd=true` 且已核验 | 开启 60 分钟真实勿扰值守并发送高危消息 | 自有勿扰生效，紧急消息在安全时间响铃穿透勿扰 | NOT EXECUTED | 待白天真机采集 | NOT EXECUTED |
| 5 | 微信私聊 | NLS 已连接，微信通知开启 | 由好友发送私聊通知 | 准确识别 `WECHAT/PRIVATE`，解密与策略命中正确 | 已捕获 `WECHAT\|PRIVATE` 7 个会话（`com.tencent.mm` 累计 121 条），常规提醒判定 `IGNORE_TO_SUMMARY\|VALID` 不早叫 | `notification_records` + `conversations` + `decision_logs` 聚合核验 | **PASS** |
| 6 | 微信群聊 | NLS 已连接，微信群通知开启 | 在微信群发送带发信人消息 | 准确识别 `WECHAT/GROUP` 与发信人别名 | 已捕获 `WECHAT\|GROUP` 9 个会话，常规群提醒未误唤醒 | `conversations` + `decision_logs` 聚合核验 | **PASS** |
| 7 | QQ 私聊 | NLS 已连接，QQ 通知与锁屏开启 | 由好友发送 QQ 私聊通知 | 准确识别 `QQ/PRIVATE`，状态中心 QQ 计数增加 | 已捕获 `QQ\|PRIVATE` 2 个会话（`com.tencent.mobileqq` 累计 23 条） | `notification_records` + `conversations` 聚合核验 | **PASS** |
| 8 | QQ 群聊 | NLS 已连接，QQ 群通知开启 | 在 QQ 群发送消息 | 准确识别 `QQ/GROUP` 与发信人别名 | 已捕获 `QQ\|GROUP` 17 个会话，常规群提醒未误唤醒 | `conversations` + `decision_logs` 聚合核验 | **PASS** |
| 9 | 不同群内发信人独立规则 | 同一发信人在群 A 设为 `ALWAYS_WAKE`，群 B 设为 `NEVER_WAKE` | 分别在群 A、群 B 触发发言 | 群 A 立即唤醒，群 B 仅入摘要，互不串群 | NOT EXECUTED | 待白天真机采集 | NOT EXECUTED |
| 10 | 同一群内多个事项并存 | 同一群聊存在活跃休息会话 | 先后发送事项 A/B/C 三条独立通知 | 各自生成独立 `eventId` 与闹钟计划，互不覆盖 | NOT EXECUTED | 待白天真机采集 | NOT EXECUTED |
| 11 | 消息改期后旧闹钟不响 | 已为事项 A 调度 07:00 闹钟 | 发送改期至 08:00 的新消息 | 旧 07:00 闹钟取消，07:00 不响，仅 08:00 响 | NOT EXECUTED | 待白天真机采集 | NOT EXECUTED |
| 12 | 任务取消后闹钟不响 | 已为事项 A 调度唤醒闹钟 | 发送明确取消通知 | 计划标记 `CANCELLED`，原定时间不响铃 | NOT EXECUTED | 待白天真机采集 | NOT EXECUTED |
| 13 | AI 断网、超时、错误返回 | 开启飞行模式或填错误地址 | 发送待分析消息 | 按指数退避重试后降级本地兜底，状态中心记录降级数 | NOT EXECUTED | 待白天真机采集 | NOT EXECUTED |
| 14 | 进程被系统回收后的恢复 | 存在活跃会话与待处理任务 | 通过系统/ADB 杀进程后等待通知唤醒或重开 | `recoverPendingTasks` 与 `reconcile` 恢复有效任务与计划 | NOT EXECUTED | 待白天真机采集 | NOT EXECUTED |
| 15 | 手机重启后有效计划恢复 | 存在活跃真实值守会话与闹钟 | 重启手机并观察日志 | `BOOT_COMPLETED` 恢复自有勿扰与有效 `WakePlan` | NOT EXECUTED | 待白天真机采集 | NOT EXECUTED |
| 16 | 应用更新后自动恢复 | 存在活跃会话与 NLS 授权 | `adb install -r` 覆盖安装新版 APK | `MY_PACKAGE_REPLACED` 重连 NLS 并对账计划；Room v1→v2 非破坏性迁移保留旧数据 | 覆盖安装成功（SHA-256 一致），`PRAGMA user_version=2`，`analysis_tasks`/`alarm_execution_records` 已建，`rest_sessions=10`、`notification_records=144`、`events=33` 完整保留，NLS `user 0` 实时在线，渠道 `mImportance=4, mBypassDnd=true` | `dumpsys notification` + `run-as sqlite3` + `sha256sum` 已核验 | **PASS**（更新与迁移通过；活跃计划重排待配合有计划会话复测） |
| 17 | 通知监听中断后退出自有勿扰 | 真实值守中 | 在系统设置关闭通知访问权限 | 会话立刻转 `DEGRADED`，退出自有勿扰，记录缺口 | NOT EXECUTED | 待白天真机采集 | NOT EXECUTED |
| 18 | 低电量和系统省电模式 | 手机开启省电模式 | 运行 30 分钟值守并触发闹钟 | 观察 `setAlarmClock` 准时性与 OEM 限制表现 | NOT EXECUTED | 待白天真机采集 | NOT EXECUTED |
| 19 | 整夜 8 小时真实稳定性测试 | 权限全就绪且人工核验通过 | 夜间 8 小时完整值守至晨间 | 闹钟准时、无内存泄漏、无丢监听、晨间简报完整 | NOT EXECUTED | 待白天真机采集 | NOT EXECUTED |
| 20 | 响铃结束不重弹 + 手动结束无残留 + 分析中清数据 | 触发响铃与 AI 分析中场景 | 滑动停止响铃；手动结束休息；AI 等待时清空数据 | 停止后不重弹；结束无残留计划；清数据不生成幽灵事件 | NOT EXECUTED | 待白天真机采集 | NOT EXECUTED |
