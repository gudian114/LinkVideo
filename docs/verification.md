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
