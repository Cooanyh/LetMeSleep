# 我要睡觉 · LetMeSleep MVP 开发交接包 v0.2.0

本包用于让 Codex、Claude Code、Antigravity 或其他开发 Agent 直接开始 Android MVP 开发。

## 文件结构

```text
LetMeSleep_MVP_DevKit_v0.2/
├── AGENTS.md
└── docs/
    ├── PRODUCT_SPEC.md
    ├── ARCHITECTURE.md
    ├── MVP_TASKS.md
    ├── decision.schema.json
    ├── decision.example.json
    ├── adr/
    └── qa/
```

## 当前策略

**MVP优先，先交付可安装、可运行、可验证的产品闭环。**

本阶段不做竞品拆解，不依赖第三方项目源码，不为后续可能的功能过度设计。首版优先微信/QQ通知、应用/群聊/发信人规则、AI事件理解、唤醒时间计算、夜间/小憩、响铃和摘要。

## 如何使用

1. 将 `AGENTS.md` 放在 Android 仓库根目录。
2. 将 `docs/` 整个目录放在仓库根目录。
3. 将下方启动指令交给开发 Agent。
4. Agent 必须先检查仓库与工具链，立即开始 T0，构建成功后继续 T1。

## 给开发 Agent 的启动指令

请完整阅读仓库根目录 `AGENTS.md` 以及 `docs/PRODUCT_SPEC.md`、`docs/ARCHITECTURE.md`、`docs/MVP_TASKS.md`、`docs/decision.schema.json`。

你现在负责把「我要睡觉（LetMeSleep）」做成真实可用的 Android MVP。不要开展竞品研究，不要等待任何第三方源码，不要先搭建复杂架构。严格按 T0→T1→T2→T3→T4 推进：先建立可构建工程、权限诊断和真实测试闹钟，生成可安装 Debug APK；随后实现微信/QQ通知采集、Room归档、群聊/私聊/发信人规则、AI事件判断、时间计算、夜间/小憩会话、唤醒和摘要。

每完成一个纵向切片就实际构建和测试。禁止用假数据冒充真实功能，禁止虚构真机测试结果。Android系统权限或目标ROM限制必须如实记录，能力不足时提供影子模式和明确降级，不得错误宣称可靠值守。现在检查仓库并开始 T0，完成后继续 T1，不要停留在设计阶段。

## 注意

本包是产品和工程规范；实际 MVP 代码、最新构建/单元测试结果与真机验收状态以 [doc/progress.md](../doc/progress.md) 和 [DEVICE_TEST_CHECKLIST.md](docs/qa/DEVICE_TEST_CHECKLIST.md) 为准（当前版本 `0.2.0-mvp`，Room 数据库 `v3`）。所有 Android 平台能力与夜间/小憩真机稳定性以清单中实际实测项为准，未执行项保持 `NOT EXECUTED`。
