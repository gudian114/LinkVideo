# 第三方实现说明

`DouyinRequestSignature.java` 是抖音网页请求签名算法的 Java 适配，参考以下公开实现，进行了语言移植，并用独立固定向量与真实链接验证：

- Evil0ctal/Douyin_TikTok_Download_API：https://github.com/Evil0ctal/Douyin_TikTok_Download_API（Apache-2.0）。
- mubaiqq/dyjx 的 `douyin_abogus.py`：https://github.com/mubaiqq/dyjx/blob/main/douyin_abogus.py，其文件说明标注源实现为上述 Apache-2.0 项目，并致谢 JoeanAmier/TikTokDownloader。

参考实现的 Apache-2.0 许可证全文见 `licenses/Apache-2.0.txt`。

本项目在手机本地生成请求签名和解析公开作品，不调用上述项目的在线解析服务。

## Android 兼容组件

v0.33 使用 [AndroidX Core 1.15.0](https://developer.android.com/jetpack/androidx/releases/core#1.15.0) 处理窗口、系统栏、页面参数和版本读取。依赖包括 AndroidX 的注解、集合、架构组件、生命周期、插值、跟踪和版本化序列化组件，以及 Kotlin 标准库和 kotlinx.coroutines。AndroidX 由 Android Open Source Project 贡献者提供，Kotlin 相关组件由 JetBrains 及贡献者提供。相关 Apache License 2.0 条款见 [Apache-2.0.txt](licenses/Apache-2.0.txt)。
