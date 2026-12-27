# v0.34 本地验证

应用 `com.linkvideo.parser`，versionName `0.34.0`，versionCode 34，minSdk 26，targetSdk 35。Release 未开启调试，安装包为 384,802 字节。

## 构建稳定性

- 本地回退点为 `v0.33.0`，提交 `19ecf1509ddc258267d3f8bef2f8ddfb29347316`。已核对原源码包 234 个文件，Git 中另保留原有的在线更新清单。此次没有发布在线更新。
- 使用项目 JDK 17.0.20.1，Gradle 8.11.1，AGP 8.9.2。v0.33 以默认并行参数重跑一次通过。v0.34 保持默认分层编译和 C2，使用两个 Gradle 工作线程，关闭构建缓存，连续执行 10 轮强制重跑和 5 轮增量构建。每轮检查 Debug、Release Lint 和 Release 产物。全量每轮 74 项任务全部执行。15 份未签名 APK 的 SHA-256 一致，均为 `d87322a3ff73b291a3c68bc29d149861856f6cb3061aca161aff50c8620fe5b6`。
- 严格编译使用 `-Xlint:deprecation -Werror`。保留 Android 8.0 和 8.1 的两处签名兼容调用及局部注解。未新增 Lint 忽略项。此前 JDK 崩溃未复现，连续测试无法证明底层缺陷已经修复。

## 测试与升级

- Android Lint 8.9.2 双版本均为 0 错误、0 警告。核对了 XML、文本及 HTML。Debug 和 Release 分别执行同一套 339 项日常单元测试，均无失败、错误或跳过。独立 JUnit 复测同样通过。另有 2 项历史检查和 13 项浏览器脚本测试通过。
- 回归测试先在旧版复现“网络超时提示含验证字样时误判”，改用类型和错误码后通过。Gradle 标准测试编译还发现旧 JSON 测试数据构造方法不兼容，已修复并在两个构建类型复验。
- 用 v0.33 真实 Java 类生成模拟下载记录和草稿，使用 v0.34 读取，核对已保存量、总量、任务关联、原链接、编辑文案及暂停后继续。此验证不覆盖手机系统调度、设备存储及在线平台。
- 从最终 DEX 确认旧 CoverFormat 类、旧状态和已保存信息方法、三个旧重载和两个无参构造均已移除。保留 86 个应用顶层类。资源表保留默认、简体中文、繁体中文和英语条目。权限与 v0.33 一致。
- v2、v3 签名及 zipalign 检查通过。签名包内 53 个原始条目与强制重建包逐项一致。证书与 v0.33 一致。桌面模拟覆盖 API 26 到 35 的签名和版本读取分支。API 26、27、28、35 下将真实证书与模拟更新清单交给校验逻辑，允许 v0.33 升到 v0.34，拒绝同版、异证书、证书缺失及篡改样本。
- 新 APK SHA-256 为 `49c1fedec7ea77bc245bb1d9b25e2ab41c90c9168994d75969b994a374325cc7`。尚未进行真机或模拟器安装，见[真机清单](feature-v0.34.md)。

## 历史验证的运行方式

常规 Gradle 单元测试不依赖 v0.29。历史检查单独放在 `app/src/historicalTest`。只在持有原 v0.29 安装包、清单和打包脚本的工作目录运行。从项目根目录将该测试与已编译的应用类、JUnit、Hamcrest 和 JSON 测试库放在同一类路径下，运行 `org.junit.runner.JUnitCore com.linkvideo.parser.HistoricalReleaseTest`。

# v0.33 同版本重新打包验证

包名 `com.linkvideo.parser`，版本 `0.33.0`，versionCode 33，minSdk 26（Android 8.0），targetSdk 35。Release 未开启调试，APK 为 435,995 字节。上一包为 272,551 字节。

## 编译与自动测试

- Android Lint 8.9.2 的 Debug 和 Release 均为 **0 错误、0 警告**。分别检查 XML、文本和 HTML。没有新增 Lint 忽略规则。
- 离线强制执行编译、两套 Lint 和 Release 打包，70 项任务全部执行。Java 编译启用 `-Xlint:deprecation -Werror`。未启用 Gradle 实验性路径配置。最终构建日志没有 AAPT2 文件状态、Platform-Tools 缺失或 Java 弃用警告。
- 首次并发全量检查中，Windows 上的 JDK 17 C2 编译线程曾崩溃。临时限制本次 JVM 编译层级及并发后全量通过。原构建脚本随后成功签名打包。恢复默认 JVM 编译模式并限制为两个工作线程，再次强制执行两套 Lint，48 项任务全部通过。没有修改项目的 JVM 配置。
- 337 项 JUnit 测试和 13 项浏览器脚本测试全部通过。临时移除弃用注解后分别编译前后两份源码副本，Java 弃用警告从 16 处降至 2 处。两处局部注解仅作用于 Android 8.x 的签名读取。
- 使用 AndroidX Core 1.15.0。Release 用 R8 裁剪依赖，保留应用类及其成员。核对 DEX，86 个应用 Java 源文件对应的顶层类名均保留。未引入 ProfileInstaller 接收器。清单新增 AndroidX 的同签名级内部权限，不新增需要用户授权的权限。

## 14 处迁移与 2 处兼容代码

| 调用范围 | 迁移数量 | 处理方式 |
| --- | ---: | --- |
| 窗口和系统栏 | 7 | WindowCompat、WindowInsetsControllerCompat |
| 左、上、右、下边距 | 4 | ViewCompat 和 WindowInsetsCompat |
| 页面传参与安装确认 | 2 | BundleCompat 和 IntentCompat |
| 版本号 | 1 | PackageInfoCompat.getLongVersionCode |

[Android 签名信息字段](https://developer.android.com/reference/android/content/pm/PackageInfo#signingInfo) 从 API 28 开始提供。Android 9 及以上读取当前签名者。Android 8.0 和 8.1 仅在实际校验安装包时使用 `GET_SIGNATURES` 和 `PackageInfo.signatures`。展示版本和评估更新清单时不请求证书。[AndroidX 的签名查询接口](https://developer.android.com/reference/androidx/core/content/pm/PackageInfoCompat) 不能直接替代待安装 APK 文件的签名读取。

## 独立验签

- v2、v3 和 zipalign 均通过。证书与 v0.32 和上一版 v0.33 一致，证书 SHA-256 为 `7c23aa3891278ed66bcd46f21a1db1b5c51b88082d4e81743d843ed0868a2ad4`。
- 按 API 26、27、28 和 35 分别用 apksigner 验证。原证书的新包通过，改用其他证书签名的副本自身签名有效但证书不匹配，篡改副本完整性验证失败。
- 在电脑端将 apksig 提取的真实证书交给应用的签名比较与更新校验逻辑，使用本地模拟的更新清单。v0.32 到 v0.33 通过，同版、异证书和证书缺失均被拒绝。两个异常副本也无法通过原文件的 SHA-256 校验。测试覆盖空签名集合与额外签名者。
- 使用模拟系统接口和真实 AndroidX 版本号方法，逐一检查 API 26 至 35 的版本读取、签名分支和缺失证书处理。以上是电脑端验证，未在真机或模拟器安装，未发布在线更新。

## 文件核对

签名包中 89 个原始条目与强制重建得到的未签名包逐项一致。APK SHA-256 为 `61f4107f81b01f54f51c3239030c12c3bfc4b82ad4320fe91c3c5a7c13b2d22a`。

请通过本地 APK 覆盖安装，见[真机清单](feature-v0.33.md)。

# v0.32 本地测试版验证

- 已关闭 Gradle 构建缓存，强制重新执行 Debug 和 Release 的 Android Lint。两份 XML 报告均有 0 条问题记录，文本报告均为 No issues found。未添加屏蔽规则。
- 324 项 JUnit 测试及 13 项浏览器脚本测试通过。测试覆盖续传偏移、文件标识变化、服务器忽略范围请求、416 响应、音视频分轨保存、手动暂停、计费网络策略、地址刷新次数和分 P 识别。
- 在独立 Java 进程中模拟进程突然退出。测试数据 8,388,644 字节，写到 5,242,880 字节时直接停止进程，未执行正常收尾。新进程用桌面 SQLite 记录和磁盘文件恢复，从旧进度补下 3,145,764 字节。经 MP4 结构检查后，完整样本的 SHA-256 与原样本一致。
- 本机 HTTP 回环服务在 346,715 字节处中断一次 200 响应，检查第二次请求中的 Range 和 If-Range，返回 206。恢复后的 1,049,093 字节与原样本逐字节一致。
- 使用 v0.31 归档中的旧版任务、草稿和结果类生成序列化数据。v0.32 能恢复运行中任务、已完成文件位置和关联草稿。旧版本未保留的临时字节无法恢复。
- Release 包名 com.linkvideo.parser，版本代码 32，版本名称 0.32.0，minSdk 26，targetSdk 35，未启用调试。v2、v3 签名和 zipalign 验证成功，证书与 v0.31 一致。核对 APK 内的 385 个 DEX 类定义和新增设置资源。
- APK SHA-256 为 `5b64b05c2969b79ef6d4cc8f0c77e5e343c6b96b0970320a760dc939ad3c1cec`。
- 构建工具另有路径检查实验选项、缺少 SDK platform-tools、AAPT2 的 SDK 路径和旧 API 提示。它们不计入 Android Lint。
- 本轮未在真机、模拟器或线上平台运行。系统进程回收、实际平台是否支持续传、通知、授权、后台调度和覆盖安装见[真机验收清单](feature-v0.32.md)。

# v0.31 同版本重新打包验证

- Android Lint 8.9.2 在 Debug 和 Release 下均为 0 错误、0 警告。使用 --no-build-cache 和 --rerun-tasks 复查，两个 XML 报告均无问题记录。未关闭检查或增加忽略规则。
- 305 项 JUnit 测试和 13 项浏览器脚本测试全部通过。新增的 3 项回归测试在修复前均失败，修复后通过，覆盖安装权限检查、更新页背景和 4 条提示资源。
- 离线 assembleRelease 成功。APK 包名 com.linkvideo.parser，versionCode 31，versionName 0.31.0，minSdk 26，targetSdk 35。未开启调试，zipalign、v2 和 v3 签名验证通过，证书与上一份 v0.31 及 v0.30 一致。
- 核对了编译后的更新页布局和文字资源。新旧 v0.31 的 AndroidManifest.xml 内容相同，DEX 中的 364 个类名一致。新 APK 的 SHA-256 为 `a3750ce4de3d427abd8761ee72df91514a85b3c428d2450bbd47ca3380fffee6`。
- 构建工具另有路径检查实验选项、缺少 platform-tools、AAPT2 访问 SDK 路径和旧 API 提示。已核对本机 android.jar 文件和生成的 APK。上述提示不计入 Android Lint。
- 上一轮 v0.31 已在桌面完成 100000 次队列模型随机操作和 SQLite 记录回读验证。本次未修改下载模块。
- 未连接真机或模拟器，未实测平台在线下载、系统后台调度、通知交互、强制结束进程或覆盖安装。详见[改动及真机清单](feature-v0.31.md)。

# v0.30 本地候选版验证

- 290 项 JUnit 测试、13 项浏览器脚本测试全部通过。6 个本地 MP4 样本在有、无声明长度时复制结果均与原文件一致，逐个截断尾部 1 字节后均被拒绝。
- 离线 lintRelease 和 assembleRelease 成功。Lint 为 0 错误、7 个原有警告。
- APK 的包名为 com.linkvideo.parser，versionCode 为 30，versionName 为 0.30.0。未开启调试，v2 和 v3 签名有效，证书与 v0.29 一致。
- 未进行真机、模拟器、在线平台或 OTA 实测。详见 [改动及真机清单](feature-v0.30.md)。

# v0.29 自动验证摘要

日期：2026-10-09。以 v0.28 为功能基线，在独立 v0.29 目录交付；历史版本未覆盖。

- 274 项独立 JUnit 测试和 13 项生产抖音网页脚本测试通过。
- 新增合约测试确认公告包含重装后首次验证说明，仓库 README 标题为“视频解析（Android）”。
- Android 资源处理、生产 Java ECJ 编译、`lintDebug` 和 `assembleDebug` 完成，退出码均为 0。
- APK：`com.linkvideo.parser`，versionCode 29，versionName 0.29.0，minSdk 26，targetSdk 35。
- APK：187636 字节，SHA-256 `3037bdea688618d9c837a48c305ccb06eb8aab9027066c165c283b1465d0a2cb`。
- APK 内核对 315 个 DEX 类定义、下载类、OTA 类和必要资源。
- APK v2 签名证书 SHA-256 与 v0.28 一致：`7c23aa3891278ed66bcd46f21a1db1b5c51b88082d4e81743d843ed0868a2ad4`。

未连接 Android 真机或模拟器。公告实际滑动布局、重装后首条抖音验证、后续身份复用、覆盖安装和 OTA 系统安装流程仍需真机验证。
