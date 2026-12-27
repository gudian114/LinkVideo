# 视频解析（Android）

LinkVideo 是一款免费开源的 Android 应用。粘贴抖音、快手或哔哩哔哩的公开分享链接或分享文案，即可预览视频、保存 MP4 和封面。抖音和快手的图文作品支持选图下载，哔哩哔哩多分 P 视频支持选集下载。

## 下载与安装

**LinkVideo v1.0.0 界面修订版** · Android 8.0 及以上 · 版本代码 `40`

[**下载 APK 安装包**](https://github.com/gudian114/LinkVideo/releases/download/v1.0.0/LinkVideo-v1.0.0-ui-fix.apk) · [下载完整源码 ZIP](https://github.com/gudian114/LinkVideo/releases/download/v1.0.0/LinkVideo-v1.0.0-ui-fix-source.zip) · [发布说明与 SHA-256 校验值](https://github.com/gudian114/LinkVideo/releases/tag/v1.0.0)

> **升级到 v1.0.0 请手动下载 APK。** 应用内「检查更新」目前仍指向 v0.29.0。旧版提示已是最新版本时，也可以从上方链接下载。

下载后打开 `LinkVideo-v1.0.0-ui-fix.apk`，按系统提示安装。如果已安装早期的 v1.0.0，本次修订沿用相同的版本代码，可以先尝试覆盖安装。若系统拒绝同版本安装，建议保留原应用，避免卸载后丢失批量草稿、下载记录和网页验证状态。

## 界面截图

以下截图来自 v1.0.0 界面修订版的 Android 测试环境，使用示例数据。点击图片可查看原图。

<p align="center">
  <a href="docs/screenshots/v1.0.0/video.png"><img src="docs/screenshots/v1.0.0/video.png" width="31%" alt="首页解析成功后的视频预览、文案和下载按钮"></a>
  <a href="docs/screenshots/v1.0.0/gallery.png"><img src="docs/screenshots/v1.0.0/gallery.png" width="31%" alt="图文解析页多选图片并下载"></a>
  <a href="docs/screenshots/v1.0.0/batch.png"><img src="docs/screenshots/v1.0.0/batch.png" width="31%" alt="批量解析页中的视频结果和待解析链接"></a>
</p>

<details>
<summary>查看更多截图 · 下载管理、分 P 选集与浅色主题</summary>

<p align="center">
  <a href="docs/screenshots/v1.0.0/download.png"><img src="docs/screenshots/v1.0.0/download.png" width="31%" alt="下载任务菜单中的继续下载、刷新地址和清理选项"></a>
  <a href="docs/screenshots/v1.0.0/parts.png"><img src="docs/screenshots/v1.0.0/parts.png" width="31%" alt="哔哩哔哩多分 P 视频的选集面板"></a>
  <a href="docs/screenshots/v1.0.0/theme.png"><img src="docs/screenshots/v1.0.0/theme.png" width="33.5%" alt="浅色界面中的主题选择面板"></a>
</p>

</details>

## v1.0.0 使用指南

新版底栏可以直接切换「首页」「下载」「批量」「设置」。首页将手动输入和剪贴板解析分开，下载与批量页面支持多选操作，设置中新增了浅色和深色主题。

### 首页

1. 在来源平台复制一条分享内容，回到首页点「粘贴并解析」。也可以先在输入框中编辑内容，再点「开始解析」。
2. 解析成功后可以预览视频、编辑并复制文案，或点「下载视频」「下载封面」。点「更多」可复制视频链接或查看原视频。
3. 处理下一条作品时点「换链接」。要再次获取当前作品的信息，点「重新解析」。

| 作品类型 | 保存方法 |
| --- | --- |
| 抖音、快手图文 | 解析后自动进入图文页。可以单张查看和下载，长按图片进入多选，或点「一键下载全部」。 |
| 哔哩哔哩多分 P 视频 | 点「选择分 P」，按标题和时长勾选要保存的分集，再点「下载选中」。各分集按原编号保存到同一作品目录。直接点「下载视频」只保存当前分 P。 |

### 下载

在「下载中」「已完成」「失败」之间切换，查看进度、打开文件或重试失败任务。暂停后可以继续下载。只有服务器支持续传且已有数据通过校验时，应用才会接着上次的进度下载。

- 视频、封面和图文分别保存在公共目录 `Download/视频/`、`Download/封面/` 和 `Download/图文/` 下。
- 清理列表时，选择「仅删除记录，保留文件」会保留已下载的成品。选择「同时删除手机中的文件」并确认后，对应文件也会被删除。
- 在「设置 → 下载与网络」中可将同时下载任务数设为 1～4 个，并设置网络恢复后自动继续、移动网络自动续传和失效地址自动刷新。

### 批量

1. 点「添加链接」，每条填入一个视频链接，最多 10 条。点「一键解析」后，结果按输入顺序显示。遇到重复作品时，可跳过重复项、全部保留或返回修改。
2. 点「一键下载」保存有效的视频结果。只想下载部分视频时，点页面顶部的数量（例如 `3 / 10`）进入选择模式，勾选视频后再下载。
3. 修改链接后需要重新解析，标为「旧结果」的视频不会下载。点「清空全部」会清除批量草稿，已经加入下载列表的任务不受影响。

批量页只处理视频。图文作品请在首页解析。批量处理哔哩哔哩链接时只下载当前分 P，需要选集时请使用首页。

### 设置

- **外观与语言** 支持跟随系统、浅色和深色主题。语言可跟随系统，也可选择简体中文、繁体中文或英语。
- **批量解析** 可调整选择方式、解析后是否预览视频，以及返回首页时是否清空内容。
- **关于 LinkVideo** 可查看公告、本版更新内容和 GitHub 仓库，也可以通过「联系作者」复制邮箱。

## 常见问题

**抖音解析一直在等待怎么办？**

在「设置 → 解析」中打开「显示抖音解析网页」，返回首页重新解析，按平台页面提示完成验证。卸载重装会清除应用内的抖音访客身份，首次解析可能需要再次验证。

**为什么有些链接解析失败？**

应用尝试读取公开页面。需要登录、付费或受地区限制的作品，以及已删除的内容，都可能无法解析。平台页面变化也会影响结果。出现「查看错误详情」时，可打开后点「复制错误详情」，检查内容后再反馈给作者。应用不会自动上传诊断信息。

**下载需要哪些权限？**

Android 8 和 9 首次保存文件时会请求存储权限，Android 10 及以上无需授予存储权限。应用不要求导入账号 Cookie，也不会把分享链接发送到第三方解析服务。请只保存你有权使用的内容，并遵守来源平台的规则。

## 从源码构建

准备 JDK 17、Android SDK 35 和 Build Tools 35.0.0。解压源码后，用 Android Studio 打开包含 `settings.gradle` 的目录，或在该目录用 PowerShell 运行以下命令。

```powershell
.\gradlew.bat assembleDebug
```

调试安装包位于 `app/build/outputs/apk/debug/app-debug.apk`。如需运行两种构建的单元测试和 Lint 检查，可执行以下命令。

```powershell
.\gradlew.bat --max-workers=2 testDebugUnitTest testReleaseUnitTest lintDebug lintRelease
```

`assembleRelease` 生成未签名 APK。源码不包含发布签名私钥，自行签名的安装包无法直接覆盖使用其他证书签名的版本。

简体中文文案维护在 `app/src/main/res/values/` 下的 `strings.xml` 和 `download_messages.xml` 中。Gradle 会自动生成简体中文语言资源。

## 项目文档

[历史版本记录（至 v0.38）](docs/release-history.md) · [平台适配说明](docs/platform-adaptation.md) · [第三方实现与许可](docs/third-party-notices.md) · [设计与实现计划](docs/superpowers/)

历版功能说明 · [v0.38 稳定性优化](docs/feature-v0.38.md) · [v0.37 分 P 下载](docs/feature-v0.37.md) · [v0.36 批量并发与续传](docs/feature-v0.36.md) · [v0.35 自动定位](docs/feature-v0.35.md) · [v0.34 下载提示](docs/feature-v0.34.md) · [v0.33 图集与语言](docs/feature-v0.33.md) · [v0.32 下载恢复与去重](docs/feature-v0.32.md)
