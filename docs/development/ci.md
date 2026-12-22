# Android CI

CI 的事实来源是 [Android Community Beta](../../.github/workflows/android-beta.yml)、[扩展兼容性工作流](../../.github/workflows/android-emulator-extended.yml) 和 [发布工作流](../../.github/workflows/android-release.yml)。本文只解释稳定的职责，不记录某次运行状态。

## PR / main 分层

普通 PR 和堆叠 PR（包括以其他功能分支为目标的 PR）均自动触发 Android Community Beta；只在开 PR、推送更新或重开时触发；同一个 PR 的新提交会取消过时运行，互不影响的 PR 不会相互取消。push 仍只限 `main`，不会为普通分支再跑一遍。PR 仅验证，不发布；手动验证分支使用 `workflow_dispatch` 并保持 `publish=false`。已打开的堆叠 PR 不会因工作流改动而追溯触发，需在其包含新版工作流后发生新的 PR 事件，或手动验证当前分支。

| 阶段 | 真实执行内容 |
| --- | --- |
| Repository static analysis | actionlint + ShellCheck、zizmor、markdownlint-cli2、Lychee、本 Fork 极少量发行边界检查 |
| Debug compile + APK | 单个 Gradle 图真实编译 Kotlin/JVM/instrumentation 测试源码、构建 app/test APK、校验 debug APK 签名及元数据，预取 SDK 并保存可复用任务输出 |
| JVM + Robolectric | Gradle 校验共享编译缓存并执行标准 `:app:testDebugUnitTest`（包含原 API 33 smoke 用例） |
| Android Lint | 标准 `:app:lintDebug`，Error/Fatal 直接失败 |
| Other packages | Diagnostic、unsigned Release 分别独立构建和报告 |
| Emulator | API 33/35 的真实 `connectedDebugAndroidTest`、UI/Room/截图测试 |
| Required CI summary | 汇总上述 workflow job 结果；不承担仓库权限/分支规则职责 |

静态分析成功后，Debug compile + APK、Diagnostic、unsigned Release 并行；Debug producer 成功后，JVM、Lint 和 API 33/35 emulator 同时开始，优先恢复同-run Debug producer 的 Gradle 任务输出缓存并执行原生 AGP 图。候选构建是无发布权限的提前执行，失败 PR 可能消耗更多 Runner 分钟；所有阶段仍必须通过最终门禁才能发布。仅确切 PR merge 的维护 Markdown 改动可跳过 Android 阶段；main、手动、同步候选仍运行全部门禁。Required CI summary 仍要求所有 P3 与设备任务成功。main 的 P3 Release job 还会验证并上传唯一的 unsigned universal APK；完整 gate 通过后，发布 workflow 直接签名这一同-run不可变 artifact，不再二次构建。

## 社区工具而非自建解析器

通用检查交给维护成熟的工具：

- **actionlint**：GitHub Actions YAML、表达式、`needs`、action input 等工作流语义，并调用 ShellCheck 检查内嵌 shell。
- **zizmor**：GitHub Actions 安全静态分析。
- **markdownlint-cli2**：Markdown 结构和格式。
- **Lychee**：本地文档链接有效性。
- **Gradle / AGP / Android Lint**：依赖解析、编译、资源与 Android 静态分析。
- **JUnit / Robolectric / AndroidJUnitRunner**：真实测试发现、执行和失败状态。
- **action-junit-report**：读取 Gradle 已生成的标准 JUnit 报告并在 Actions 中展示，不重新定义“哪些测试算通过”。
- **nick-fields/retry**：每个独立 Gradle Runner 通过共享 toolchain action 先执行 `gradlew help --info`，仅对插件解析/配置准备做有界重试；Robolectric SDK 预取仍单独处理。真正的 Kotlin 编译、Lint、APK 构建、JUnit 断言和 Android instrumentation 从不重试。

仓库不维护工作流 YAML 文本捕捉测试、测试源文件库存脚本、自定义 JUnit XML 判定器或 Maven HTTP 探针。

## Robolectric 范围

PR lane 设置 `robolectric.enabledSdks=33,35,36` 并预取相应 Android JAR，减少普通 PR 的下载成本。显式要求旧 SDK 的测试不会被宣称为 PR 已覆盖。

每月扩展检查的 legacy lane 设置 `LUMI_ROBOLECTRIC_LEGACY=1`，额外准备 API 26/28/29/30/31/32/34，随后运行同一个标准 `:app:testDebugUnitTest`。两条 lane 使用相同的测试发现逻辑，没有自定义 test shard。常规与 legacy JVM 使用一个有界 1536 MiB Gradle test worker，避免双 worker 试验中观察到的 native graphics 挂起；仍由 Gradle 原生发现全部 class，worker 生命周期不变；常规 JVM Job 优先复用同-run Debug producer 的编译任务输出，SDK 预取和完整测试复用其 Runner 内的 Gradle daemon，不再重复执行已包含在完整测试中的 smoke 用例；现代全量 JVM 步骤设置 20 分钟超时；日志静默 120 秒时收集 JVM 线程栈与内存快照到同-run 诊断 artifact，不重试或跳过测试。

## Emulator

PR 阻塞矩阵使用 API 33/35。GitHub Actions Runner 是本地没有 Android SDK 或物理设备时的正式远程执行环境。脚本选择明确的 instrumentation smoke class，保存运行期全量 logcat、crash buffer、环境、最终窗口层级及实际交互截图；测试成败直接采用 `:app:connectedDebugAndroidTest` / AndroidJUnitRunner 退出码，不再由 Python 二次解释 XML。

标签回归覆盖真实分类 Activity → 标签管理 Activity、分类书籍页长按 → 标签选择器、保存和重新打开，以及真实 Room 持久化。测试数据只在隔离的测试安装中建立并清理。Compose Test 通过生产界面语义触发导航、等待目标 Activity 内容，并验证布局及选中状态；Espresso 用于应用内真实 Back，UI Automator 用于外部系统窗口及截图/层级证据；截图由实际 emulator 渲染，不是设计示意图。截图证据不等同于 golden 像素基线；现有图标像素差测试继续保留。

| 范围 | PR 必须通过 | 扩展 / 手动 |
| --- | --- | --- |
| Android API | 33、35 手机 | 26、33、36 手机与 API 36 平板 |
| 标签页面主题 | Lumi、Material 3、液态玻璃组件 | 真实页面简体中文/深色/大字号场景 |
| 用户入口 | 分类管理、长按书籍、跨目录选择、确认/取消并重新进入 | 同路径扩展环境 |
| 全量 instrumentation | 明确 smoke 类 | 手动 `run_full_instrumentation` |
| Macrobenchmark | 不运行 | 手动 `run_macrobenchmarks`，数据仅供参考 |

设备测试的语义点击不等同于系统输入焦点。标签旅程在入口与系统 Back 前确认真实 Activity 窗口焦点；仅对已观察到的系统 Quickstep / Pixel Launcher ANR 标题执行一次明确的 Close app 操作，先保存截图和窗口层级，并记录 logcat。其他 ANR、应用崩溃、焦点无法恢复及重复出现的弹窗仍失败；不设置全局 hide_error_dialogs，不重试 Back 或测试。保留全部导航与持久化断言。UI Automator 的 `pressBack()` 返回值依赖 Accessibility 事件，不能作为按键注入成功的独立断言；参考 [AndroidX PopupTest](https://android.googlesource.com/platform/frameworks/support.git/+/011c1887cc8af30b8974a321c44ec2ac3be44afa/compose/ui/ui/src/androidDeviceTest/kotlin/androidx/compose/ui/window/PopupTest.kt) 使用 `Espresso.pressBack()`，并验证关闭菜单后仍停留在管理页、再次 Back 才返回分类页。折叠 Scaffold 同时组合大、小标题，不以标题节点的唯一性或消失作为页面身份；通过 RESUMED 且拥有窗口焦点的实际 Activity 类型（管理页还核对 `book_tags` 路由）及真实可见内容联合确认导航。不直接调用 Activity 的 Back dispatcher。

UI 文字与图标：书籍详情采用 Compose 标准单行输入，在实际 Activity 中验证长标题首尾编辑、作者保存、取消及 Room 持久化；标题几何由共享 MainTabHeader 测试覆盖。`python3 tools/audit_ui_emoji.py` 枚举应用源码、XML 和网页资源中的候选固定 Emoji，供人工区分界面图标与正文、用户数据、解析器字符表或技术注释；它不是行为测试，也不自动改写用户内容。新界面优先复用 AppIcons 的开源矢量图标；纯状态标题不加装饰图标。

UI Automator 和 Compose Test 已足以覆盖当前流程。Maestro/Appium 仅在需要独立于 instrumentation 的发布 APK 黑盒验收时选用，不默认安装第二套 UI 测试框架。物理 GPU、厂商 ROM 等在 Beta 发布后用设备农场或实机补充；这些手动检查不阻塞 Beta，规定的自动化模拟器测试仍须通过。

API 26/33/36 手机与 API 36 平板的扩展 emulator、完整历史 Robolectric 和可选 Macrobenchmark 位于每月运行、也可手动触发的 workflow。阻塞矩阵的 Debug producer 在一个 Gradle 图中编译 app/JVM/instrumentation 测试并构建 app/test APK，保存可复用的 Gradle 任务输出缓存。设备任务优先恢复同-run APK Job 的缓存（不可用时使用已有回退键），由 Gradle 验证任务输入，在启动 emulator 前运行原生 `assembleDebug` / `assembleDebugAndroidTest`，再执行标准 `connectedDebugAndroidTest`。不替换 AGP APK 生产者、不排除编译或打包任务；不可缓存的任务仍正常执行，不保证 APK 只构建一次。预构建与设备测试复用同一 Runner 的 Gradle daemon，并在 Job Summary 记录实际编译/打包任务状态及 task cache 命中统计；Lint、Debug APK、Diagnostic、Release 也复用各自 Runner 的 daemon。各设备独立上传 JUnit、截图与日志。完整测试模式仍使用 AndroidJUnitRunner 发现，不通过脚本解析结果替代 Gradle。

### Room 与 Compose 异步同步

真实 Room 事务提交、后台查询 Flow 发射、Compose 重组和弹窗关闭是不同的完成条件。UI 测试在保留数据库断言的同时，使用有界 `waitUntil` 等待用户可见、可点击的目录行或删除后的行消失；不能把编辑框中相同的文字当成目录行，也不能用固定 sleep、重跑或取消断言代替同步。

参考 [Compose 官方同步指南](https://developer.android.com/develop/ui/compose/testing/synchronization) 的外部异步工作等待方式，以及 [Now in Android Build workflow](https://github.com/android/nowinandroid/blob/2982e63cb691ad49cd009aab43dc206fee6699c2/.github/workflows/Build.yaml) 的 Gradle 原生测试任务和 JUnit XML 归档。保留本项目现有 JVM/设备测试分层与失败门禁。

### 阅读器日夜模式回归

同一主题套装与阅读布局的排版共享，配色分别保存。JVM 测试检查真实模型和 DataStore 的反复编辑、重载、旧配置迁移及布局隔离；API 33/35 smoke 使用真实设置面板的 Compose 语义动作切换日夜模式、修改字号，并检查滑块状态、生产阅读器状态解析与独立文字颜色。该组件集成测试不等于完整 Reader Activity、进程重启或系统跟随模式验收，后者应继续使用真实设备流程及系统配置覆盖。

### 参考实现

- [AnkiDroid emulator matrix](https://github.com/ankidroid/Anki-Android/blob/e87e18a57a03add43520a0eca3229c7013da3293/.github/workflows/tests_emulator.yml)：PR 与扩展设备分层，平板进入定期/手动矩阵，Gradle 缓存只由主分支写入。
- [AnkiDroid TagsDialogScreenshotTest](https://github.com/ankidroid/Anki-Android/blob/e87e18a57a03add43520a0eca3229c7013da3293/AnkiDroid/src/test/java/com/ichi2/anki/dialogs/tags/TagsDialogScreenshotTest.kt)：使用明确标签夹具，分别覆盖空目录、选中状态和方向。
- [AntennaPod checks](https://github.com/AntennaPod/AntennaPod/blob/4dd48842391846fcb4b64071b11734cb70bf7943/.github/workflows/checks.yml)：先构建测试 APK，再启动 KVM emulator；测试夹具独立建立、清理，失败时保存原生报告。
- [Now in Android adaptive screenshots](https://github.com/android/nowinandroid/blob/2982e63cb691ad49cd009aab43dc206fee6699c2/app/src/testDemo/kotlin/com/google/samples/apps/nowinandroid/ui/NiaAppScreenSizesScreenshotTests.kt)：明确窗口尺寸与布局场景；其标签测试也覆盖大字体。Lumi 先用 Robolectric qualifiers 和语义断言覆盖同类风险，真实截图作为运行证据；尚无受审查的 Roborazzi golden 基线。

- [AndroidX AppCompat NightModeTestCase](https://android.googlesource.com/platform/frameworks/support/+/f2e05c341382db64d127118a13451dcaa554b702/appcompat/appcompat/src/androidTest/java/androidx/appcompat/app/NightModeTestCase.kt)：反复切换日夜、验证颜色、跟随系统与 Activity 重建；不通过固定延时掩盖问题。
- [Now in Android ThemeTest](https://github.com/android/nowinandroid/blob/2982e63cb691ad49cd009aab43dc206fee6699c2/core/designsystem/src/test/kotlin/com/google/samples/apps/nowinandroid/core/designsystem/ThemeTest.kt)：组合配置下的实际颜色方案及 CompositionLocal 断言。
- [Now in Android SettingsDialogTest](https://github.com/android/nowinandroid/blob/2982e63cb691ad49cd009aab43dc206fee6699c2/feature/settings/impl/src/androidTest/kotlin/com/google/samples/apps/nowinandroid/feature/settings/impl/SettingsDialogTest.kt)：使用 Compose Test 验证实际设置项的可见性和选中状态。
- [Compose 配置覆盖与状态恢复](https://developer.android.com/develop/ui/compose/testing/common-patterns)：使用 DeviceConfigurationOverride.DarkMode、FontScale 和 StateRestorationTester；后者只验证 Composable 保存状态，不代替 DataStore 或真实进程重启。

只迁移适合 Lumi 的测试设计与工作流思路，不复制 GPL 源码，不增加无实际断言的测试，不将重复测试用于掩盖不稳定失败。

## 回归证据（Red → Green）

先在修复前的独立验证分支上移植不依赖修复实现的回归测试（包含所需测试依赖），通过现有 workflow_dispatch 运行并保存失败 job、测试名、堆栈、截图及 SHA。再将同一测试运行在修复分支上；两次使用相同 API、主题、语言和数据。基线失败必须来自目标行为，而不是编译失败、网络或测试环境错误。若无法复现，PR 应注明未复现的条件，不得将绿色 CI 当成已证明的根因。

运行证据位于每个 API 的 Actions artifact；`final-screen.png` 和 `final-hierarchy.xml` 是测试结束时的尽力收集（可能已卸载应用），关键页面应在测试内部截图。失败日志不上传用户真实书库、密钥或私人数据。

## 失败排查

1. 绑定当前 head SHA，先看最早失败 job。
2. 静态分析失败就修 workflow/docs，不启动 Android 重任务。
3. 编译失败先修编译；Robolectric/JUnit 失败读取真实测试名、stack trace 和原生 XML/HTML 报告。
4. 网络/CDN 失败与业务断言分开处理。Gradle Wrapper 使用 60 秒网络超时；每个 Runner 的插件准备及 Robolectric SDK 预取分别最多尝试 3 次、间隔 60 秒。插件准备使用 `--info` 记录依赖仓库解析信息，不以先前 Runner 的成功代替本 Runner 的解析结果。固定依赖版本；Google Maven 按 Android/Google/AndroidX group 过滤，现有 Google Cloud Central 镜像解析完整 Central 依赖图（包括传递 BOM 和父 POM），Foojay 由 Plugin Portal 解析。采用 setup-gradle 的 external 模式与标准 actions/cache restore/save，构建文件哈希变化可回退同一 Gradle Wrapper 版本的缓存；可信 main 及同仓库 PR 的 Debug producer 在编译打包后、消费测试之前保存缓存；PR 缓存由 GitHub 隔离在 merge ref，fork 只读。任务输出缓存优先恢复当前 Job 的历史 lane（Lint、Diagnostic、Release 等），JVM、Lint 与设备优先恢复本次 Debug producer；保留旧键回退。可信打包 Job 保存各自的成功任务输出，常规设备矩阵恢复依赖和可复用任务输出，不重复上传缓存；扩展矩阵仅可信 main 的 API 36 手机 lane 保存缓存；已关闭 PR 的 merge-ref 缓存由独立、无 checkout 的最小权限 workflow 每周清理，也支持手动触发。缓存命中不是门禁成功的替代条件。
5. Kotlin 编译、Robolectric/JUnit 断言、Lint 和 instrumentation 不使用自动重试；这些失败必须按真实根因修复。

发布权限和签名边界见 [发布指南](release.md)。

完整 Release/Diagnostic Lint 与历史兼容矩阵各每月运行一次，也能按需手动运行；常规 PR 与签名发布沿用原有自动门禁。

## 自动上游同步

[上游同步工作流](../../.github/workflows/sync-upstream.yml) 只由维护者从 Actions 按需触发。目标是吸收 `huangder/Lumi_Books` 上游公开代码，而不是把 Community 分支重置为上游。

1. 从两仓库最近共同祖先执行标准 Git 三方合并，**从不重置或强推 `main`**。上游已在历史中时，不创建多余提交。
2. 即便没有文本冲突，只要上游和 Community 自分叉点以来改过同一个文件，或者上游修改了发行版本、OSS source set、构建、签名/CI、Community 规范、启动清单、应用字符串等受保护路径，就视为**需要产品语义审查**，不自动入 `main`。
3. 对完全无冲突且无社区文件交叉修改的合并，先创建唯一 `sync/verify-*` 候选分支，使用 `workflow_dispatch` 运行完整 Android Community Beta CI（JVM/Robolectric、Lint、Debug/Diagnostic/Release、API 33/35 emulator）。候选分支**不读取发布签名密钥，也不发布 APK**。
4. 候选 CI 通过后，重新确认 `main` 与上游都没有更新，使用普通 Git fast-forward 推送到 `main`。因为 `GITHUB_TOKEN` 发出的 push 不会触发其他工作流，必须再次显式 `workflow_dispatch` 主分支 CI；只有该次完整门禁通过、且版本未发布，才允许已有的固定签名 Beta 发布流程运行。
5. 真正的 Git 冲突创建指向上游跟踪分支的 Draft PR；无文本冲突但存在社区改动交叉、候选 CI 失败、分支并发移动或主分支拒绝更新时，创建指向合并候选的 Draft PR。**不会悄悄选择上游版本、删改社区特性或把失败当成通过。**
6. 所有 PR 必须由维护者解决冲突、复核 Community 行为并通过标准 CI 后再合并。若 GitHub 对 Actions 自己创建的 PR 显示需要批准，请先解决冲突并按提示批准其 PR 检查。不要为自动开跑引入 PAT 或给 PR 写权限。

工作流仅在本 Fork 的默认分支持有临时写权限，并对外部来源的合并候选保持只读检查；不要求配置 Personal Access Token 或额外的签名 Secret。受保护分支规则如禁止机器人直接推送，则会退化为审查 PR，而非绕过规则。

这套机制保护**已明确改动的社区文件与经过测试的行为**，但不能绝对识别未覆盖的跨文件语义变化；重要的上游架构变化仍需人工审查和回归测试。

## 已合并分支清理

[分支清理工作流](../../.github/workflows/prune-merged-branches.yml) 改为按需手动触发，不随每次 `main` push 运行。仅检查 Community 开发分支（`community/*`）和上游审查分支（`sync/upstream-*`）；只有同仓库 PR 已合并至 main、合并提交仍在 main 历史中、分支 SHA 完全匹配已合并 PR 的 head，且没有开放 PR 时，才使用 Git lease 安全删除分支。并发新增提交、未合并分支、main 和其他分支一律保留。清理不使用发布密钥，也不影响 APK 发布门禁。
