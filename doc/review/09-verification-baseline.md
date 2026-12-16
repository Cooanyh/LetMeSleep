# 09 验证基线、构建测试结果与覆盖缺口

## 审查基线

- 分支/HEAD：`main`，`805fba2`（2026-12-16 17:54:36 +08:00）。
- 审查快照（2026-12-16 21:46–22:16）包含 37 个已修改跟踪文件及多项未提交/未跟踪新代码（Briefing、统一睡前检查、设置子页等），不代表仅 `805fba2`。
- 业务代码与测试未改动；仅新增 `doc/review/` 审查报告。
- 主审全量审查读取 `AGENTS.md`、`docs/PRODUCT_SPEC.md`、`docs/ARCHITECTURE.md`、`docs/decision.schema.json`、`docs/briefing.schema.json` 及构建/清单配置；8 个子智能体按模块并行覆盖 `app/src/main` 业务源码、相关测试和交付文档。

## Gradle 实际执行记录

环境事实：系统默认 `java` 与混合大小写环境变量 `Java_Home` 指向 JDK 11，而 AGP 8.9.2 要求 JDK 17；直接用 `gradlew.bat`/`./gradlew` 在默认环境下会失败。主审改用本机 Microsoft OpenJDK 17.0.11.9 直接启动 Gradle Wrapper，执行了：

```bash
"/c/Program Files/Microsoft/jdk-17.0.11.9-hotspot/bin/java.exe" -Xmx64m \
  -classpath gradle/wrapper/gradle-wrapper.jar \
  org.gradle.wrapper.GradleWrapperMain \
  testDebugUnitTest assembleDebug lintDebug --console=plain
```

结果：

| 检查 | 结果 | 证据 |
|---|---|---|
| `testDebugUnitTest` | **通过**：32 个测试套件、170 项测试，0 失败、0 错误、0 跳过 | `app/build/test-results/testDebugUnitTest/TEST-*.xml` |
| `assembleDebug` | **通过**：`BUILD SUCCESSFUL in 4m 22s`，55 个任务（2 执行、53 up-to-date） | `app/build/outputs/apk/debug/app-debug.apk`（约 21 MB） |
| `lintDebug` | **通过**：0 errors，92 warnings | `app/build/reports/lint-results-debug.{xml,txt,html}` |
| 仪器测试/真机测试 | **未执行**（本次审查未连接设备，仓库无 `app/src/androidTest` 用例） | 仅静态审查；未把文档中的历史真机记录当作本次结论 |

Lint 警告分布：`GradleDependency` 54、`UseKtx` 18、`ModifierParameter` 8、`AndroidGradlePluginVersion` 3、`ObsoleteSdkInt` 2、`UseOfNonLambdaOffsetOverload` 2、`MonochromeLauncherIcon` 2、`ImplicitSamInstance` 1、`InlinedApi` 1、`OldTargetApi` 1。

说明：JDK 选择问题是本机环境差异，未计入产品缺陷；`InlinedApi` 指向 `Notification.EXTRA_IS_GROUP_CONVERSATION` 字符串常量，编译期内联，未发现对应运行时崩溃；`OldTargetApi` 与发布配置收敛相关，已在 `08-ui-report-quality-release.md` REP-11 记录。

### 验证后的并行修改与第二次重跑说明

- 在报告写作期间（22:17–22:22），工作区出现并行开发修改：`LetMeSleepApp.kt`、`MainActivity.kt`、`Daos.kt`、`InboxScreen.kt`、`RestSessionManager.kt`、`LocalBriefingGenerator.kt`、`PillowPostComponents.kt`、`UiFormatters.kt` 及若干测试文件的 mtime 更新；同时系统进程中存在外部启动的 `gradlew.bat --no-daemon assembleDebug testDebugUnitTest lintDebug` 构建。
- 主审针对上述 22:17 变更复核了本次审查的核心结论：`RestSessionManager` 仍只在结束路径加锁并忽略清理失败，`MainActivity` 仍以 `remember` 保存子页/归档状态，`InboxScreen` 新建规则触发器仍未消费，`LocalBriefingGenerator` 仍把 `SESSION_END` 计入提前唤醒，`PillowPostComponents` 的重复 key/排版问题仍在，故报告结论不因上述小改而撤销；但具体行号可能向后偏移数行，以文件+定位文本为准。
- 22:22 左右主审再次执行 `testDebugUnitTest` 时与外部 Gradle 构建并发冲突：`compileDebugKotlin` 通过（仅 `MenuBook` 弃用警告），`compileDebugUnitTestKotlin` 报大量 `Unresolved reference` 并提示 “Detected multiple Kotlin daemon sessions”，同时观察到外部构建仍在运行。该次失败不视为源码回归结论，也不覆盖 21:52–21:56 成功基线；在稳定工作区完成最终修改后应重新执行 `testDebugUnitTest assembleDebug lintDebug`，以最新结果为准。

## 测试套件分布（32 个文件，170 项）

- `data/alarm` 3、`data/analysis` 3、`data/briefing` 1、`data/db` 1、`data/notification/parser` 1、`data/session` 2
- `domain` 端到端 1、`domain/analysis` 9、`domain/briefing` 3、`domain/model` 2、`domain/policy` 1、`domain/scheduling` 1、`domain/security` 1、`domain/session` 1
- `feature/report` 1、`ui/components` 1

## 通过单测但不能证明正确的关键区域

1. **无真实 Android 组件测试**：`AlarmTriggerReceiver`、`AlarmDispatchService`、`AlarmRingingService`、`RingingActivity`、DND `AutomaticZenRule`、`NotificationListenerService`、权限/渠道、`MainActivity` 导航与生命周期没有仪器/Compose 测试；现有闹钟/会话测试主要用 Fake DAO/Scheduler 或直接调纯逻辑，覆盖不到贪睡 token 复用、`onNewIntent` 旧状态、FIRING 后取消、进程死亡恢复。
2. **Room 迁移测试不执行真实 SQLite 迁移**：`DatabaseMigrationContractTest` 只比较导出 schema JSON 列名与源码关键字；本次子智能体用内存 SQLite 重放迁移结构未发现确定性问题，但不能替代 `MigrationTestHelper`/Robolectric 真实升级测试。
3. **分析链路测试不覆盖对抗输出与提交冲突**：缺 AI 严格 Schema/宽松解析、`urgency=UNKNOWN` 紧急保护、AI 兜底覆盖高风险既有事件、模糊取消保护保留旧计划、stale 提交后重分析/缺口、上下文顺序/裁剪、空闲任务、`INFERRED` 发信人硬静默等用例。
4. **简报测试主要覆盖纯生成/校验快乐路径**：未覆盖 evidence-only 绕过、AI 省略高风险头条、重复 eventId/articleId、同一期正常结束闹钟的 `actualWakeCount`、地点“改为”误报改期、并发删除/重生成、12 条 shortNews 挤掉本地受限项；`PillowPostPhase3RegressionTest` 的“exact LazyColumn indices”只断言 key 存在，不断言 itemIndex。
5. **状态/隐私/交互无 UI 测试**：首页/设置页默认值水合竞态、`ON_RESUME` 闭包、睡前检查跨窗口丢选项、规则触发器重复消费、AI Key 自动联网、锁屏隐私、大字体/触控目标、清空全表计数均无测试。
6. **构建通过不代表发布就绪**：本次验证是 Debug 构建与 JVM 单测；`targetSdk=35`、release 未开启 minify、`androidTest` 基础依赖未实际使用，也未验证真机锁屏/Doze/厂商后台行为。

## 结论使用方式

- 本目录所有缺陷均为当前源码静态审查结论；除本文件的 Gradle 结果和“子智能体内存 SQLite 结构重放”外，没有通过运行复现并发/时序/系统行为问题。
- 修复优先级按 README 的主审归并清单执行；修复缺陷后应补充对应回归测试（尤其是 P0/P1），再重新执行 `testDebugUnitTest assembleDebug lintDebug` 与目标真机验收。
