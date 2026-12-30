<div align="center">
  <img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher_round.png" width="104" alt="我要睡觉应用图标">
  <h1>我要睡觉 · LetMeSleep</h1>
  <p><strong>让闲聊等到睡醒，给急事留出起床时间。</strong></p>
  <p>为 Android 设计的休息值守助手，支持夜间睡眠、短时小憩和醒后简报。</p>
  <p>
    <img alt="Android 8.0 及以上" src="https://img.shields.io/badge/Android-8.0%2B-28785A">
    <img alt="测试版 0.3.1" src="https://img.shields.io/badge/Beta-0.3.1-6752C3">
    <img alt="Kotlin" src="https://img.shields.io/badge/Kotlin-2.1.20-7054BA">
    <img alt="Jetpack Compose" src="https://img.shields.io/badge/UI-Jetpack%20Compose-285DA9">
  </p>
  <p>
    <a href="https://static.coren.xin/letmesleep/releases/LetMeSleep-0.3.1-beta.apk"><strong>下载 Android 测试版</strong></a> ·
    <a href="https://static.coren.xin/letmesleep/index.html">体验交互演示</a> ·
    <a href="https://static.coren.xin/letmesleep/wake.mp4">观看 52 秒视频</a> ·
    <a href="https://github.com/Cooanyh/LetMeSleep/issues">反馈问题</a>
  </p>
</div>

> [!IMPORTANT]
> **当前为测试版。** 通知可能缺失，判断可能出错，系统也可能限制后台运行。请先做锁屏响铃测试，重要行程另设备用闹钟。

## 如果早会提前了

你原本打算睡到 **09:00**。同事在群里问谁要带咖啡，随后主管通知线上早会改到 **08:00**。这两条消息需要不同的处理方式。

| 时间 | 发生了什么 | 值守示例 |
| --- | --- | --- |
| 07:12 | 同事问谁要带咖啡 | 归入摘要，留到醒来再看 |
| 07:15 | 早会提前，且需要你参加 | 从 08:00 扣除 15 分钟准备和 15 分钟缓冲，安排 07:30 唤醒 |
| 07:30 | 到达计划唤醒时间 | 尝试响铃。可以停止响铃继续休息，也可以结束休息并阅读枕边报 |

这是虚构场景，假设已开启真实值守、权限正常且通知内容足够。若事情必须马上处理，应用会尝试立即唤醒。若原定起床时间已经够早，同一件事不必再设更早的闹钟。

## 应用预览

| 夜间睡眠 | 短时小憩 | 唤醒规则 |
| :---: | :---: | :---: |
| <img src="docs/images/ui-night.png" width="248" alt="夜间睡眠模式中的起床时间和真实值守开关"> | <img src="docs/images/ui-nap30.png" width="248" alt="短时小憩模式中选择休息三十分钟"> | <img src="docs/images/shot-rules.png" width="248" alt="按会话预览唤醒策略"> |

以上为模拟器截图。截图中的权限未就绪状态、示例会话和演示视频不代表真机值守结果。

## 第一次使用

1. **安装并检查权限。** 下载 [v0.3.1 Beta](https://static.coren.xin/letmesleep/releases/LetMeSleep-0.3.1-beta.apk)，打开「设置 → 权限与响铃诊断」，按需检查通知访问、通知发送、精确闹钟、全屏提醒与勿扰权限。
2. **选择消息来源。** 在「消息监听来源」中选择微信或 QQ。需要时，可按应用、会话或发信人调整唤醒策略。使用云端分析前，请先配置服务并确认发送范围。
3. **先用影子模式。** 选择夜间睡眠或短时小憩，观察消息如何归档、何时建议唤醒。影子模式只模拟判断，不自动开启勿扰或响铃。
4. **验证后再开启真实值守。** 检查闹钟音量和后台耗电设置，实际锁屏测试响铃。确认诊断通过后，开启「真实值守」并开始休息。
5. **醒来查看枕边报。** 先看重要事件，再查看群聊摘要。样报用于预览版式，内容独立于真实通知记录。

<details>
<summary><strong>安装要求、升级与校验</strong></summary>

| 项目 | 当前发布包 |
| --- | --- |
| Android | 8.0 及以上（API 26+） |
| 包名 | <code>com.letmesleep.app</code> |
| 版本 | <code>0.3.1</code>（versionCode 3） |
| 下载大小 | 14,381,224 字节，约 14.4 MB |
| APK SHA-256 | <code>fd105b8c9dda30aae920dfe54e2e6afe087070b97f3166d6a739536c5bcbfbc9</code> |

0.3.1 起可在「设置 → 检查更新」手动检查并下载新版，安装前会校验安装包，休息会话期间无法下载安装。0.3.0 用户需先从官网手动覆盖安装 0.3.1。如果内置浏览器拦截下载，请用系统浏览器打开官网。已安装 Debug 版或自行签名版本时，签名差异可能阻止覆盖安装。卸载会清除本地数据，请先保存重要信息。

用 PowerShell 核对安装包：

~~~powershell
Get-FileHash -Algorithm SHA256 .\LetMeSleep-0.3.1-beta.apk
~~~

</details>

## 隐私与限制

- **通知范围**　仅处理 Android 提供的通知。应用不读取微信或 QQ 的聊天数据库。未送达、被折叠或隐藏的内容，以及图片和语音，都可能无法判断。
- **本地记录**　通知、事件和简报保存在设备上，可在「隐私保护与数据清理」中管理。通知可能包含他人信息，请谨慎授权。
- **可选云端 AI**　需自行配置服务并明确同意。相关通知内容可能发往你指定的服务商。请先检查上传预览、脱敏选项和会话限制。不希望外发内容时，选择仅本地模式。
- **唤醒边界**　AI 提供事件判断，本地规则和调度器决定是否响铃。强行停止、关机、后台冻结及权限变化都可能使提醒失效。详见[设备测试清单](docs/qa/DEVICE_TEST_CHECKLIST.md)。

## 开发与构建

**源码版本提示**　当前公开主分支仍为 0.3.0，官网 0.3.1 安装包含应用内更新功能，相关源码尚未合入主分支。

项目采用 Kotlin、Jetpack Compose、Room、DataStore 和 Coroutines。准备 JDK 17 或 21、Android SDK Platform 35 及对应构建工具。在 Android Studio 中打开仓库根目录并完成 Gradle 同步，或使用随仓库提供的 Gradle Wrapper。

**Windows PowerShell**

~~~powershell
java -classpath gradle/wrapper/gradle-wrapper.jar org.gradle.wrapper.GradleWrapperMain assembleDebug testDebugUnitTest lintDebug
~~~

**macOS / Linux**

~~~sh
sh gradlew assembleDebug testDebugUnitTest lintDebug
~~~

调试包位于 `app/build/outputs/apk/debug/app-debug.apk`。本地构建不需要项目的发布密钥。单元测试不能替代真实设备上的锁屏、勿扰和整夜值守验证。

| 目录 | 职责 |
| --- | --- |
| [domain](app/src/main/java/com/letmesleep/app/domain) | 事件分析、策略判断、唤醒时间计算和简报生成 |
| [data](app/src/main/java/com/letmesleep/app/data) | 通知接入、存储、AI 服务和闹钟调度 |
| [feature](app/src/main/java/com/letmesleep/app/feature) | 睡眠、消息、设置、响铃和简报界面 |
| [单元测试](app/src/test) · [仪器测试](app/src/androidTest) | 业务回归与 Android 环境验证 |

[产品设计](docs/PRODUCT_SPEC.md) · [技术架构](docs/ARCHITECTURE.md) · [事件数据结构](docs/decision.schema.json) · [开发进度](doc/progress.md)

## 反馈与贡献

欢迎在 [Issues](https://github.com/Cooanyh/LetMeSleep/issues) 提交复现步骤、预期结果和实际表现。涉及响铃时，请注明 Android 版本、手机型号、值守模式和锁屏状态。请使用虚构消息，遮挡截图中的姓名、群名、设备序列号及密钥。

提交代码前请运行相关测试，并注明未验证的设备行为。仓库当前未附开源许可证，如需分发或商用，请先联系维护者确认授权。
