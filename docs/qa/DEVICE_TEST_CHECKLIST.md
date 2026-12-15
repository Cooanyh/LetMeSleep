# LetMeSleep MVP 真机与稳定性测试清单（T0–T4）

- 版本：v0.2.0-mvp
- 当前真机执行状态：**未执行（当前开发环境未连接实体 Android 设备 / `adb devices` 为空）**
- 本地构建与单测状态：已通过 `assembleDebug`、`testDebugUnitTest`、`lintDebug`

> **诚实原则**：本清单中所有真机项当前均为 **NOT EXECUTED**。在目标真机完成以下全部验证前，真实值守能力应视为“待真机验证”，不得对用户宣称已通过国产 ROM 后台或锁屏响铃验证。

---

## 1. T0 目标手机权限与响铃探针步骤

1. 安装 Debug APK：`adb install -r app/build/outputs/apk/debug/app-debug.apk`
2. 打开「首页 → 系统诊断」：
   - 授予 **通知访问 (NLS)** 并确认状态变为「已授权且已连接」。
   - 授予 **POST_NOTIFICATIONS**（Android 13+）。
   - 授予 **精确闹钟 (SCHEDULE_EXACT_ALARM)**（Android 14+ 需手动允许）。
   - 授予 **勿扰策略访问 (DND)**。
   - 检查 **全屏提醒 (Full-Screen Intent)** 与 **闹钟通知渠道**（重要性 >= HIGH，允许绕过勿扰）。
3. 点击「预览闹钟铃声」，确认 `USAGE_ALARM` 通道正常出声且不修改系统媒体音量。
4. 点击「10秒后测试闹钟」，立即锁屏，观察 10 秒后是否亮屏弹出 `RingingActivity` 并响铃，点击「停止并确认」后是否停止。

## 2. T1 微信 / QQ 样本采集步骤

1. 在「消息」页确认「微信」「QQ」监听开关已开启。
2. 使用另一台设备向本机发送以下 4 类真实测试消息，并记录本机「消息」页的 `visibility`（`FULL`/`PARTIAL`/`MISSING`）与 `senderConfidence`：
   - **微信私聊**：普通文本、长文本、撤回/隐藏详情设置下的通知。
   - **微信群聊**：单条消息、多条折叠消息（`[N条] 群名`）、同一群内不同发信人。
   - **QQ 私聊**：普通文本、TIM/QQ 客户端版本差异。
   - **QQ 群聊**：`群名` + `发信人: 正文`、合并摘要通知。
3. 核对「未知发信人」是否明确标为 `UNKNOWN`，确认未将同名昵称跨群合并。

## 3. T3–T4 稳定性与异常降级测试矩阵

| 测试项 | 预期行为 | 当前状态 |
|---|---|---|
| 锁屏 & Doze 定时唤醒 | `setAlarmClock` 准时触发 `RingingActivity` | **NOT EXECUTED**（需真机） |
| 后续可信消息改期/取消事件 | 新 revision 替换旧 `WakePlan`，旧闹钟不响 | 单测通过；真机 **NOT EXECUTED** |
| 夜间睡眠 & 30 分钟小憩闭环 | 启动自有 `AutomaticZenRule`，结束时自动撤销并生成简报 | 状态机单测通过；真机 **NOT EXECUTED** |
| 通知监听权限被撤销/服务断开 | 会话转 `DEGRADED`，自动关闭自有勿扰规则，写入 `CoverageGap` | 代码已接线；真机 **NOT EXECUTED** |
| 精确闹钟权限运行中被撤销 | Outbox 记录失败并标记会话 `DEGRADED` | 代码已接线；真机 **NOT EXECUTED** |
| AI 断网 / 超时 / HTTP 429 | 降级至 `LocalFallbackAnalyzer`，不静默丢消息 | 单测通过；真机 **NOT EXECUTED** |
| 手机重启 / 时区变更 / 系统时间变更 | `BootReconcileReceiver` 触发 `reconcileActiveSession` | 代码已接线；真机 **NOT EXECUTED** |
| 国产 ROM 后台限制（MIUI/HyperOS/ColorOS/OriginOS） | 记录是否需要自启动/无限制电池策略及实际存活表现 | **NOT EXECUTED**（需目标真机） |
