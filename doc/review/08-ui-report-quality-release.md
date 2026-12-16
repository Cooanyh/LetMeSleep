# 08 简报刊物界面、测试质量与发布配置审查

## 审查范围

- `feature/report/**`：`BriefingScreen.kt`、`BriefingArchiveScreen.kt`、`BriefingAuditSubpage.kt`、`PillowPostComponents.kt`、`PillowPostTheme.kt`、`BriefingPreviewFixtures.kt`
- `MainActivity.kt`/`AppSubpage.kt` 中简报与子页导航状态
- `app/src/test/**` 覆盖分布、`app/build.gradle.kts`、`gradle/libs.versions.toml`、`README.md`、`docs/qa/DEVICE_TEST_CHECKLIST.md`、Manifest 与备份/提取规则

## 发现

### REP-01【P1】“标记处理/恢复待处理”会覆写事件领域状态，并复活已取消事项

- **证据**：`BriefingScreen.kt:187-189,300-303,351-364,613-627`；`data/briefing/BriefingRepository.kt:213-246`；`PillowPostComponents.kt:785-791,2328-2339`
- **触发与影响**：`handledEventIds` 同时包含 `RESOLVED/CANCELLED`，文章/待办“已标记处理”入口对 `isHandled=true` 再次点击得到 `nextHandled=false`；`markArticleHandled` 把所有 `relatedEventIds` 无条件写 `RESOLVED` 或 `OPEN`。打开任一 CANCELLED 报道/待办点击“已标记处理”会把事件从 CANCELLED 改成 OPEN（复活）；标记处理又把 CANCELLED 改成 RESOLVED。页面仍按固化快照展示，提示却写“已恢复为待处理”，重复点击只会继续写 OPEN。事件活跃查询/摘要/后续唤醒判断会被污染。
- **建议**：把“读者收藏/已处理标记”和事件生命周期彻底解耦；若确需恢复，持久化每事件原始状态，只允许恢复用户标记为已处理的 RESOLVED，绝不改 CANCELLED；补取消态往返与混合 eventIds 测试。
- **置信度**：高，静态确认。

### REP-02【P2】显式目标失效时静默展示别的期刊/会话，历史提示被抑制，审计页错配最近会话

- **证据**：`BriefingScreen.kt:134-157`；`MainActivity.kt:214-217,289-305`；`BriefingArchiveScreen.kt:214-218`；`BriefingAuditSubpage.kt:110-116`；`PillowPostComponents.kt:421-427`
- **触发与影响**：
  1. `targetSessionId` 找不到就回退 `defaultIssue`，且 `isHistoricalDefault` 仅在 target 为空时为真；在档案馆删除当前期刊后返回，或点已清理/过期通知的简报深链，会静默显示默认/最新刊且不显示“往期”提示。
  2. 从超过最近 20 次会话的旧刊或样报打开“值守报告”，审计页取 `recentSessions.firstOrNull()`，展示的是最新真实会话的数据且无目标标识。
- **建议**：显式 target 必须按 id 在完整会话表精确查询；加载/不存在/已删除独立错误态，禁止 fallback；删除当前刊时清理父级 target；样报隐藏审计入口或明确标注“最近值守”。
- **置信度**：高，静态确认。

### REP-03【P2】文章详情弹层跨会话保留，后续收藏/标记会写到新期刊

- **证据**：`BriefingScreen.kt:233,248-303,338-364`；`MainActivity.kt:127-135`
- **触发与影响**：`activeDetail` 不绑定 `sessionId`；详情打开时收到另一会话简报通知触发 onNewIntent，旧详情仍显示，sid 取当前 displayIssue.sessionId，而收藏/标记/反馈仍用旧 `articleId`/`eventIds`；写进新 sessionId 下不存在的旧文章，详情证据按新会话重新加载造成错配；`actionNotice`/TOC 也不清理。
- **建议**：详情/TOC 请求绑定 owningSessionId；`displayIssue.sessionId` 变化时清空详情、TOC、提示和样报状态；写入用请求自身捕获的 sessionId 并校验仍为当前；补会话切换测试。
- **置信度**：高，静态推断，触发需详情打开期间切刊。

### REP-04【P2】Activity 重建丢失子页、归档筛选、样报预览、详情和沉浸模式状态

- **证据**：`MainActivity.kt:119-125`；`BriefingScreen.kt:146,233-239`；`AppSubpage.kt:3-14`；`BriefingArchiveScreen.kt:123-124`
- **触发与影响**：仅 `selectedTab`、`selectedBriefingSessionId` 用 `rememberSaveable`；`activeSubpage`、`archiveUiState`、`briefingNavHidden`、`showSamplePreview`、`activeDetail`、TOC、关于本期、沉浸模式等均 `remember`。旋转、折叠屏切换、字体/深色变化或进程重建后，档案馆/审计/设置子页直接消失回主标签，筛选/预览/详情/删除确认全丢。
- **建议**：路由与子页状态放 `rememberSaveable`/`SavedStateHandle` 或 Navigation；归档 UI 状态持久化；为 recreate/process-death 写 UI 测试。
- **置信度**：高，静态确认。

### REP-05【P2】值守报告派生数据对“同长度更新”不刷新，队列快照与新决策也漏键

- **证据**：`BriefingAuditSubpage.kt:151-166,168-197`；`GuardHealthReportBuilder.kt:64-72,92`
- **触发与影响**：`LaunchedEffect` 只以消息/事件/决策/缺口/闹钟执行/反馈/关注的 `.size` 为键，队列 `queueState` 完全不在键中；AI 仪表盘 effect 未包含 decisions 内容。停留在报告页时，执行记录 `REGISTERED→AUDIO_PLAYED/USER_ACKNOWLEDGED`、决策验证状态变化、gap 关闭等列表长度不变的变化不重算；分析队列积压变化不刷新；新决策追加后仪表盘调用/成功率/成本不更新。
- **建议**：使用 StateFlow/`combine` 派生或把完整列表/队列快照纳入 key；避免 size-only key。
- **置信度**：高，静态确认。

### REP-06【P2】大字体/窄屏/横屏下关键布局截断、挤压，“关于本期”弹层无法滚动

- **证据**：`PillowPostComponents.kt:487-511,311-392,1599-1626,2684-2756`；`BriefingArchiveScreen.kt:300-515`
- **触发与影响**：报头固定 34dp+40sp 无权重/换行策略；顶部工具栏“私人刊物+目录+历史报刊+收藏+更多”挤单 Row；待办三个可点击文本无 FlowRow/weight；About BottomSheet 11 行普通 Column 无 `verticalScroll`，大字体/横屏底部校验范围不可达；档案馆页头固定不滚，膨胀时挤压列表。
- **建议**：操作区用 FlowRow/自适应列宽，取消刚性单行；About 加滚动；3360dp、fontScale 1.5/2.0、横屏做 Compose/截图测试。
- **置信度**：高，静态布局推断，未截图。

### REP-07【P2】核心阅读操作触控区远小于 48dp，易误触父级或相邻动作

- **证据**：`PillowPostComponents.kt:1432-1439,1409-1421,1599-1625,901-905,1241-1245,2440-2443`；`BriefingScreen.kt:1007-1030`
- **触发与影响**：收藏报道图标仅 16dp 且直接 clickable；查看依据/事件进展是纯文字高度；待办“标记已处理/加入持续关注/查看消息依据”无 padding；目录 chip 约 30dp 高。这些目标位于整行/整卡 clickable 内，16dp 收藏或相邻 8dp 间距的 chips 命中率低，点偏会落到父级打开详情，不满足 48dp 触控建议。
- **建议**：用最小 48dp 触控容器（视觉保持小尺寸）、相邻动作增加间距或列表化，消除嵌套小目标与整卡 clickable 冲突。
- **置信度**：高，静态推断。

### REP-08【P2】关键 Android UI/导航/交互零自动化测试；TOC 精确索引测试未断言 itemIndex

- **证据**：`app/build.gradle.kts:84-87` 仅 JUnit/coroutines-test 及未使用的 androidTest 基础依赖，无 Compose ui-test/Robolectric/room-testing；无 `app/src/androidTest`；`app/src/test` 现有 32 个测试文件/170 个 `@Test`；`feature/report/BriefingSanitizerTest.kt:6-34` 仅纯字符串；`PillowPostPhase3RegressionTest.kt:686-705` 只断言 key 存在/缺失，未断言 `itemIndex`
- **触发与影响**：Mark handled 状态污染、错误回退、跨会话写入、重建丢状态、贪睡 token、连续闹钟、DND 清理、触控/布局等均无自动化测试；TOC 与 LazyColumn 实际索引漂移也无保护。
- **建议**：加入 Robolectric/Compose UI 测试覆盖 MainActivity 深链/重建/返回栈、详情跨 session、归档删除/筛选、标记/收藏手势与 TOC `animateScrollToItem` 目标；真机/模拟器仪器测试覆盖 Receiver/Service/RingingActivity/DND/NLS；为各阅读模式断言具体 itemIndex。
- **置信度**：高，静态盘点；主审实测单测 170 项全部通过，但仍无 Android 集成测试。

### REP-09【P2】Room v4 迁移测试只是 schema JSON/源码字符串断言，未真正执行 SQLite 迁移

- **证据**：`DatabaseMigrationContractTest.kt:19-40,42-84,86-103`；`LetMeSleepDatabase.kt:31,197-263`；无 `room-testing`/Robolectric/androidTest
- **触发与影响**：表/列存在与源码关键字满足即可通过，无法发现迁移 SQL 类型、NOT NULL、默认值、索引、旧数据冲突导致的真机 Room 校验崩溃或丢数据。与 `05-persistence-settings.md` 的 PER-10 同源。
- **建议**：引入 `androidx.room:room-testing` + `MigrationTestHelper` 或 Robolectric SQLite，实际执行 v1/v2/v3→v4 并校验旧数据保留、唯一约束与新表/索引可用。
- **置信度**：高，静态确认。

### REP-10【P3】档案馆搜索在每个按键的 composition 主线程扫描全部已解密期刊正文

- **证据**：`BriefingArchiveScreen.kt:133-143`；`BriefingRepository.kt:284-318`
- **触发与影响**：每次输入导致父级 `archiveUiState` 变化，同步 `filterIssues` 遍历所有 issue 的标题、正文、文章段落、待办等；期刊增多后逐键主线程 CPU 扫描造成卡顿/重组延迟。
- **建议**：150–250ms debounce，在 `Dispatchers.Default` 的 ViewModel/`produceState` 中执行，或构建规范化搜索索引 Flow；避免 composable 中同步全量文本匹配。
- **置信度**：中高，静态推断。

### REP-11【P3】交付构建仍为 compile/target 35，release 不裁剪并保留未使用依赖

- **证据**：`app/build.gradle.kts:11,16,23-30,71-73`；`app/proguard-rules.pro:1-2`；`docs/qa/DEVICE_TEST_CHECKLIST.md:4`；全仓 main 未发现 `navigation-compose`、`haze`、`haze-materials` 引用
- **触发与影响**：目标机为 Android 17/API 37 而 compile/target=35，Lint 已提示 OldTargetApi；release `isMinifyEnabled=false`、规则只有占位，APK 未 R8 裁剪/混淆；3 个未使用依赖增大依赖面和包体。不会立即崩溃，但不符合发布前收敛要求。
- **建议**：确认并升级 compileSdk/targetSdk 至项目支持的最新版本；开启 release minify/shrinkResources 并做回归；移除未用依赖。
- **置信度**：高，静态配置核对。

### REP-12【P3】README/真机清单的数据库版本、测试规模和链接落后于工作区事实

- **证据**：`README.md:43` 称当前 Room 数据库 v3，且 `../doc/progress.md` 链接指向仓库外；`docs/qa/DEVICE_TEST_CHECKLIST.md:5` 称 25 套件 130 项、Room v3；实际 `LetMeSleepDatabase.kt:31` 为 version=4，`app/schemas/.../4.json` 已存在，现有 32 个测试文件/170 项
- **触发与影响**：交付/验收方会误判当前数据库版本、测试规模和 v4 迁移状态，削弱发布判断可信度。
- **建议**：同步版本、测试数量、v4 迁移状态与实测时间，修正链接；仅在重新执行后更新“全通过”陈述；不要把未跟踪的 `replay_pid62452.log`（约 1.3 MB）提交进仓库。
- **置信度**：高，静态盘点；主审已实际运行验证当前 32 套件/170 项。

## 整体风险与已核对项

- 无来自本模块的额外 P0；最高风险是 REP-01 直接改写事件领域状态。
- 样报 fixtures 仅在 `showSamplePreview` 时替换 `displayIssue`，收藏/处理/重新生成/归档多数有 `isSyntheticPreview` 守卫，未发现 fixture 直接入库；唯一明显漏口是样报“值守报告”传 null 落到最近真实会话（并入 REP-02）。
- `MainActivity`/`AndroidManifest` 未发现备份直漏：`allowBackup=false`，备份规则排除 database/sharedpref/datastore；样报、归档、触控与布局问题均为静态推断，未经截图/真机验证。
