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
