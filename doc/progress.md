# 熄屏闹钟排查 · 2026-12-16

- vivo V2309A 将前台优先级测试广播标记为 DEFERRED，延迟 32.24 秒，ADB 亮屏后才响铃，用户已停止。
- 测试及正式闹钟改用 getForegroundService 直接启动 AlarmDispatchService，正式计划沿用原有效性检查。查看闹钟只进入首页。
- assembleDebug、testDebugUnitTest 通过，46 项单测。01:23:34 覆盖安装，本机与手机 APK 哈希一致。
- 01:27:41 用户测试失败，系统允许启动服务但亮屏后仍 app=null、startForegroundCount=0，无补响。
- 01:31:14 已覆盖安装短时预启动版，哈希核对一致，assembleDebug 和 testDebugUnitTest 通过。仅设定时剩余 30 秒内的计划预启动服务并短暂持有 CPU 锁，单次上限 35 秒。
- 01:35 第三版 10 秒测试失败。26.506 调度服务已前台，27.763 熄屏，33.620 CPU 锁被释放，33.635 系统记录 fast_freezer 冻结应用，36.470 闹钟到点。01:36:09 ADB 亮屏后服务停止，未见播放。前两轮也出现同类冻结。
- 01:39 同版复测时 vivo 已选中「允许后台耗电」。普通 10 秒闹钟通过一次：04.821 熄屏，13.530 系统触发，13.563 响铃服务启动，13.567 自动亮屏，13.675 创建响铃页。音频 USAGE_ALARM 为 started、未静音，调用 UID 10015。未调整自启动或关联启动。
- 14.915 服务停止后 14.964 响铃页再次创建，18.295 退出，未见服务重启。后续排查重复弹页，另验超过 30 秒、整夜和真实勿扰场景。
- 01:45 更新恢复版已安装，构建和 46 项单测通过。未打开应用，系统通过通知监听绑定启动进程 18746，收到 MY_PACKAGE_REPLACED，日志确认已请求重连并转为 CONNECTED。未验证设备重启、活动计划重排或 vivo 关联启动策略。
- 02:38 完成 P0 收尾（`AlarmRingingService.isRinging` 防停止后重复弹页）与 P1-P4 全套功能（多事件识别、介入窗口与策略预览、唤醒晚于起床自动取消转无提醒待办、简报按会话查询、多轮模拟器、连续催促升级、等待特定消息、唤醒反馈与统计、睡前确认卡、敏感信息脱敏、来源级云端 AI 开关、仅休息采集、锁屏隐藏详情、AI 至多 3 次指数退避重试）。`assembleDebug`、`testDebugUnitTest`（15 套件 60 项全通过）与 `lintDebug` 均通过并已安装至真机。

---

# 核心可靠性与智能值守完善 · 2026-12-16 深夜无声开发阶段

## 已完成内容
1. **Room 数据库 v1 → v2 非破坏性迁移**（`LetMeSleepDatabase.kt`, `Entities.kt`, `Daos.kt`, `schemas/.../2.json`）：
   - 新增 `analysis_tasks`（可恢复分析任务队列表）与 `alarm_execution_records`（闹钟执行全链路记录表）。
   - 为 `rest_sessions`、`events`、`decision_logs` 增量加列，补充全部高频查询索引并编写 `MIGRATION_1_2`。
2. **P0-1 真实值守准入机制**（`HealthModels.kt`, `GuardReadinessEvaluator.kt`, `PermissionDiagnostics.kt`, `AlarmChannels.kt`, `AppSettingsRepository.kt`, `RestSessionManager.kt`, `DiagnosticsScreen.kt`, `HomeScreen.kt`）：
   - 区分 `UNKNOWN` / `READY` / `VERIFIED` / `DEGRADED` / `UNAVAILABLE`；将 `lockscreenAlarmVerifiedAtMillis`、`dndAlarmVerifiedAtMillis`、渠道 `canBypassDnd()`、全屏提醒与能力指纹一致性统一纳入业务层 `RestSessionManager.startSession` 准入校验。
   - 权限撤销或渠道变更自动使旧核验失效；未核验时仍允许影子模式；AI 未配置不禁用普通结束闹钟与本地规则。
3. **P0-2 长时间熄屏值守可靠性**（`AlarmDispatchService.kt`, `AlarmRingingService.kt`, `AlarmTriggerReceiver.kt`, `WakeSchedulerImpl.kt`, `TestAlarmController.kt`, `OutboxProcessor.kt`, `RestSessionManager.kt`, `RingingActivity.kt`）：
   - 长时（>30s）触发路径申请有界 15s `PARTIAL_WAKE_LOCK`；取消时完整清理 `AlarmManager`、`PendingIntent` 与 `PREPARE`；`AlarmRingingService.stop` 同步置位 `isRinging=false` 与 `lastStoppedToken` 且 `RingingActivity.onCreate`/`onNewIntent` 双重防重弹；`claimPlanForFiring` 原子抢占 + `handleWakeAction` 同 `eventId+revision` 幂等；启动/系统变更清理遗留 `FIRING` 并在精确闹钟被撤销时自动降级退勿扰。
4. **P0-3 AI 过期响应与事件一致性**（`MessageAnalysisPipeline.kt`, `DecisionValidator.kt`, `EventAggregationEngine.kt`）：
   - 事务化重新核对会话状态、消息存在性、最新策略（含等待期间改 `NEVER_WAKE`）、候选 `matchedEventId` 范围、事件未被删除（移除旧快照回退防复活）且未关闭/升版；增加高风险事件模糊取消保护。
5. **P0-4 消息分析队列可靠性**（`MessageAnalysisDispatcher.kt`, `NotificationIngestorImpl.kt`, `LetMeSleepApp.kt`）：
   - 采集落库同步创建 `AnalysisTaskEntity`；队列支持持久化恢复（`recoverPendingTasks` 跳过/过期已结束会话）、有界并发与容量、同会话有序、硬规则快速通道绕过聚合/并发限制、显式异常记录与超限写缺口。
6. **P1-1 ~ P1-5 与性能优化**：
   - 首页可展开「值守实况中心」（真实 Flow 数据、0 条明确提示非链路正常）；
   - `AlarmExecutionTracker` 四状态追踪 + 简报执行记录展示 + `DiagnosticReportExporter` 本地脱敏诊断报告导出；
   - 三档隐私等级（标准/严格匿名化/仅本地）、全字段脱敏与真实上传预览、睡前交代仅本次有效/常用交代/简报命中高亮、OpenAI `usage` token 解析 + 群聊 3 秒聚合 + 单次会话 AI 预算上限；
   - 消除 `HomeScreen` / `RingingActivity` 1 秒全页重组、`LocalCipher` 缓存 `SecretKey`、加解密移至 `Dispatchers.IO`、`NotificationIngestorImpl` 解密缓存与 `AppIconImage` `LruCache(64)`。

## 当前验证状态
- `testDebugUnitTest`：**18 套件 82 项测试全部通过**（0 失败，0 跳过）。
- `assembleDebug`：构建成功，APK `app/build/outputs/apk/debug/app-debug.apk` SHA-256 = `5027918421CAA83964303694B8905935BF6EE153E9D401229F4EFB1F7D162234`。
- `lintDebug`：0 错误，84 警告（无本轮新增高危警告，主要为 `GradleDependency` 54 与 `UseKtx` 15）。
- 真机验证：受深夜静音限制，本轮未安装 APK 也未执行任何有声/亮屏/勿扰真机测试；20 项白天待验证场景已维护在 `docs/qa/DEVICE_TEST_CHECKLIST.md`（均标 `NOT EXECUTED`）。

---

# 白天真机复测与误唤醒优化 · 2026-12-16 13:25

1. **针对昨晚 8 小时实测 2 例误唤醒优化**：修复 `UiFormatters.formatUrgencyLabel` 补全 `TIME_BOUND` / `CAN_WAIT` 中文显示；优化 `OpenAiCompatibleAiProvider` 系统提示词区分常规事前叮嘱与早于起床时间的紧急截止；`WakeTimeCalculator` 对 `CAN_WAIT + HIGH + 无截止时间` 改为延后至计划起床后在简报突出提示；`BriefingScreen` 误唤醒反馈新增「保持智能策略」选项与课表背景引导。`testDebugUnitTest` 18 套件 **83 项全通过**，APK SHA-256 = `108E8C4D92BA749CA04C525CAD31D39D9722A6C025B8D158DF553DDA72AF9FF4`。
2. **真机安装与数据库迁移**：`adb install -r` 覆盖安装至 vivo V2309A (`10AE461CPJ0062Y`)，设备包哈希与本地完全一致；Room v1→v2 非破坏性迁移成功（`PRAGMA user_version=2`，`rest_sessions=10`、`notification_records=144`、`events=33` 完整保留）。
3. **白天真机实测通过项**（已更新至 `docs/qa/DEVICE_TEST_CHECKLIST.md`）：
   - **#16 应用更新后自动恢复**：NLS `user 0` 实时在线，渠道 `mImportance=4, mBypassDnd=true`。
   - **#1 / #2 锁屏与 5 分钟以上熄屏响铃**：`alarm_execution_records` 实测 `ccae75a7 | SESSION_END | USER_ACKNOWLEDGED | 67ms | NON_INTERACTIVE`，`mZenMode=ZEN_MODE_OFF`，无残留前台服务。
   - **#5 ~ #8 微信/QQ 四类消息与常规提醒不早叫**：`com.tencent.mm` 121 条（私聊 7 / 群聊 9）、`com.tencent.mobileqq` 23 条（私聊 2 / 群聊 17），`decision_logs` 实测常规提醒输出 `IGNORE_TO_SUMMARY | VALID` 未误唤醒。

## 下一步交接总结（可直接复制到白天新会话）
> 请在白天可执行有声与真机测试的环境下继续 LetMeSleep 项目验证：
> 1. 当前工作区已完成 Room v1→v2 迁移、P0-1~P0-4 可靠性加固、P1-1~P1-5 功能与性能优化，本地 `assembleDebug`、`testDebugUnitTest`（18 套件 82 项全通过）与 `lintDebug`（0 错误）均已通过，APK SHA-256 为 `5027918421CAA83964303694B8905935BF6EE153E9D401229F4EFB1F7D162234`。
> 2. 请先检查 `git status`（注意保留工作区既有的 `hs_err_pid*.log`/`replay_pid*.log` 不提交）并确认是否提交本轮代码，随后通过 `adb install -r` 安装调试包至 vivo V2309A (`10AE461CPJ0062Y`)。
> 3. 依次执行 `docs/qa/DEVICE_TEST_CHECKLIST.md` 第 5 节的 20 项白天真机测试（重点验证 60s/5m/30m/8h 熄屏响铃、真实勿扰穿透、微信/QQ 四类样本、改期取消不重响、进程回收与重启恢复），回填实际结果与脱敏日志证据。
