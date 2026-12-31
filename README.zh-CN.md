# Toki 字幕版 2.1.80（200）

**免 Root 请配合 [Toki LSPatch](https://github.com/w0201a/Toki-LSPatch/releases/latest) 使用。** 已有 Root 的设备可通过 LSPosed 加载。两种方式使用同一个通用包。

[下载正式版](https://github.com/w0201a/Toki-Subtitle/releases/tag/v2.1.80) · [校验文件](SHA256SUMS-2.1.80.txt) · [相比 2.1.66 的新增功能与历史修复](RELEASE_NOTES_2.1.80.md) · [验证范围](docs/FEATURE_STATUS_ZH.md)

看视频时，字幕会随当前播放器移动。打开评论区后，可以逐条切回原文。在「页面内部净化」里可分别设置搜索、收件箱与视频页的控件。批量准备离线评论和字幕时，可在「下载 → 离线视频」开启多线程下载与翻译。

赞助完全自愿，不影响功能使用。可在首页打开「赞助字幕版开发」，选择微信或支付宝并保存原图扫码。收款码作为应用公开资源随源码发布。

[最近更新](CHANGELOG.md) · [问题与修复记录](docs/ISSUES_AND_FIXES.md) · [链接说明](docs/LINKS.md) · [发行流程](RELEASING.md)

此仓库仅发布应用源码、构建脚本和必要资源；不包含签名密钥、设备诊断、真机截图或 TikTok APK／反编译文件。

<img src="https://raw.githubusercontent.com/MeiYongAI/Toki/main/docs/assets/toki.svg" align="right" width="96" height="96" alt="Toki 图标">

Toki 字幕版为 TikTok 提供字幕样式、评论翻译、播放控制与页面净化。

[![构建](https://github.com/w0201a/Toki-Subtitle/actions/workflows/build.yml/badge.svg)](https://github.com/w0201a/Toki-Subtitle/actions/workflows/build.yml)
[![许可证：MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)
[![Android 9+](https://img.shields.io/badge/Android-9%2B-3DDC84.svg)](#使用条件)

[English](README.md) · **简体中文**

[下载](https://github.com/w0201a/Toki-Subtitle/releases/latest) ·
[字幕版仓库](https://github.com/w0201a/Toki-Subtitle) ·
[原作者／上游仓库](https://github.com/MeiYongAI/Toki) ·
[更新日志](CHANGELOG.md) ·
[问题反馈](https://github.com/w0201a/Toki-Subtitle/issues/new/choose) ·
[字幕版 Telegram 群组](https://t.me/Toki_Subtitle)

Toki 提供信息流过滤、播放控制、媒体工具和区域设置，采用 Material 3 界面，
提供 57 种界面语言选项。

> **AI 生成声明：** 本模块使用 AI 生成的代码进行开发，可能存在错误。
> 请在使用前了解变更并充分测试，不要将其视为可靠性保证。
>
> **隐藏应用列表（HMA）：** 请勿向 TikTok 隐藏 Toki。Toki 不提供 HMA 兼容性支持，
> 详情见[常见问题](#常见问题)。

## 目录

- [安装](#安装)
- [使用](#使用)
- [主要功能](#主要功能)
- [常见问题](#常见问题)
- [开发](#开发)
- [参与贡献](#参与贡献)
- [支持开发](#支持开发)
- [免责声明](#免责声明)
- [许可证](#许可证)

## 安装

请先在独立 Toki 中导出设置。正式版与 Debug 版签名不同，遇到签名冲突时请保留原数据，核对安装来源。

## 使用条件

| 条件 | 支持范围 |
| --- | --- |
| Android | Android 9（API 28）及以上 |
| 免 Root | [Toki LSPatch](https://github.com/w0201a/Toki-LSPatch/releases/latest)，按管理器说明配置目标 TikTok 和外部模块 |
| Root | 支持 **libxposed API 102** 的 LSPosed |
| TikTok | 免 Root 验证机使用 **47.6.3**，已核对 192 升级到 200 后的模块加载与配置读取 |
| 模块作用域 | `com.zhiliaoapp.musically` 或 `com.ss.android.ugc.trill` |

适配以官方 TikTok 客户端为基础。不同渠道的同版本可能包含不同代码。第三方改版客户端和其他构建的兼容性需单独验证。

### 启用模块

1. 从[正式版页面](https://github.com/w0201a/Toki-Subtitle/releases/tag/v2.1.80)下载并安装 `Toki-Subtitle-2.1.80-universal-release.apk`。
2. **免 Root 设备** 在 Toki LSPatch 中核对目标应用与外部模块。已配置外部模块时，更新独立 Toki 即可。旧内嵌模式的副本不会随之更新，详见[免 Root 诊断](docs/NO_ROOT_DIAGNOSTIC_ZH.md)。
3. **Root 设备** 在 LSPosed 中启用 Toki，勾选实际使用的 TikTok。两种方式任选其一。
4. 重新打开 TikTok，等适配完成后返回 Toki 首页，核对加载版本和配置状态。若仍是旧版本，先核对管理器中选择的模块和目标应用。

## 使用

在 TikTok 内长按底部「首页」打开模块设置，长按字幕可打开字幕编辑器。

在 Toki 中设置功能、切换界面语言、查看功能状态，或从首页导入、导出配置。

例如，想过滤广告时，在信息流设置中启用广告过滤，重启 TikTok；
打开 TikTok 后，再回到 Toki 查看该功能的状态。

- **按提示重启：** 新启用的功能，以及地区伪装、播放倍速和沉浸布局的设置变化，
  可能需要新的 TikTok 会话。功能状态页提示需要重启时，请强行停止 TikTok 后重新打开。
- **查看功能状态：** 状态页区分已请求的设置与本次会话实际应用的设置，
  并报告适配失败。已安装的过滤、清屏等功能会在会话中接收配置更新。
- **备份配置：** 重装或大幅调整设置前先导出配置，需要时从首页导入。

### 手动开启多线程下载与翻译

在「下载与离线」的离线视频区域，打开「多线程下载与翻译」，阅读影响说明并点「确认开启」。新安装和旧版本升级默认关闭。导入配置不会启用此选项。已开启的功能按各自的联网设置运行，单独开启加速不会启动下载或自动翻译。

**开启前请注意**　并行请求会占用更多带宽，可能加快流量消耗、增加耗电和发热、影响播放流畅度。服务端限流或重试也可能拖慢速度，建议在稳定的 Wi-Fi 下使用。出现卡顿或发热时可直接关闭，已发出的请求会继续完成。

在已适配的离线视频手动下载流程中，Toki 最多将视频分两组提交，传输速度和连接数由 TikTok 决定。常规评论引擎的原文、离线翻译、媒体分别最多同时处理 3、4、2 项。离线字幕和评论区自动翻译各最多 3 项。关闭后 Toki 各队列逐项处理，视频按原生方式提交。

## 主要功能

| 分类 | 功能 |
| --- | --- |
| 字幕与评论 | 原生或自定义样式、方向锁与拖动、评论和回复翻译、单条原文切换、评论贴纸保存。 |
| 信息流过滤 | 跨视频列表过滤广告，包含作者主页。推荐页支持过滤直播、图文、标记为 AI 生成的视频与照片、话题及创作者推荐卡片，按关键词、作者、时长、播放量和点赞量筛选，并阻止离线视频插入。 |
| 页面布局净化 | 分别选择顶栏、底栏、搜索页、收件箱和视频页的控件。支持按组件调节透明度、渐隐时间和恢复显示。 |
| 播放控制 | 自定义倍速、自动清屏、全屏播放、进度条设置与跨视频页面的自动连播增强。 |
| 媒体与工具 | 优先使用无水印下载地址、自定义保存目录、音频限制处理、翻译选项，以及评论原文或译文复制。 |
| 区域设置 | 在 TikTok 内伪装地区、SIM 卡、语言、时区与位置，显示作者地区。 |
| 便捷管理 | 功能状态查看、配置导入导出、自动查找适配方法，以及 57 种界面语言选项。 |

## 常见问题

### 方法查找完成后如何生效

查找结束后，查看首页的加载版本与适配结果，再切换视频检查对应功能。
如果方法查找失败，请在 Toki 查看功能诊断并[反馈问题](#参与贡献)。

### 扫描窗口出现前 TikTok 就闪退

如果使用了隐藏应用列表（HMA），请检查是否向 TikTok 隐藏了 Toki
（`io.github.meiyongai.toki`）。已有旧实现的用户日志确认，隐藏 Toki 后，
扫描窗口初始化时查询不到模块包并引发闪退。当前源码已修改相关资源加载路径，
但受影响设备及其 HMA 配置尚未完成实机验证。

请取消对 TikTok 隐藏 Toki 的规则，或停用 TikTok 的 HMA 隐藏规则，
然后强行停止 TikTok 并重新打开。**Toki 不提供 HMA 兼容性支持，
使用时请勿向 TikTok 隐藏 Toki。**

如果仍然闪退，请在[错误报告](#参与贡献)中补充 HMA 版本，
并附上同一次启动的 LSPosed 日志和崩溃日志。

### 修改设置后没有效果

免 Root 请检查 Toki LSPatch 的外部模块，Root 请检查 LSPosed 作用域。核对 TikTok 加载的版本和功能开关，按状态页提示重启。反馈适配问题时，请注明 TikTok 版本、下载渠道及加载方式。

## 开发

[w0201a/Toki-Subtitle](https://github.com/w0201a/Toki-Subtitle) 维护字幕版源码、问题反馈与发行版，由 154Er 与 Gi-Ai154M 维护。原作者为 [MeiYongAI](https://github.com/MeiYongAI/Toki)。[原项目模块目录](https://github.com/Xposed-Modules-Repo/io.github.meiyongai.toki)属于上游，不分发本字幕版 APK。字幕版发布流程见 [RELEASING.md](RELEASING.md)。

### 开发环境

| 组件 | 版本或要求 |
| --- | --- |
| IDE | Android Studio，或 Android SDK 命令行工具 |
| Gradle 运行环境 | JDK 21；Java 源码与目标级别为 17 |
| Android SDK | Platform 37（`platforms;android-37.0`）、Build Tools 37.0.0 |
| 构建插件 | Android Gradle Plugin 9.4.0；Kotlin Compose 插件 2.2.10 |
| Gradle | 9.7.1，项目已提供 Wrapper |
| 应用 SDK 级别 | `compileSdk = 37`、`targetSdk = 35`、`minSdk = 28` |

依赖从 Google Maven 和 Maven Central 获取，Gradle 插件还使用 Gradle Plugin Portal。
在本机将 `JAVA_HOME` 或 Android Studio 的 Gradle JDK 设置为 JDK 21，
通过 `ANDROID_HOME` 或本地 `local.properties` 指定 SDK。仓库不保存特定电脑的路径。

### 构建与测试

克隆仓库，并安装 CI 使用的 SDK 组件：

```bash
git clone https://github.com/w0201a/Toki-Subtitle.git
cd Toki-Subtitle
sdkmanager "platforms;android-37.0" "build-tools;37.0.0"
```

构建 Debug APK，并运行与 [CI](.github/workflows/build.yml) 一致的检查任务：

```bash
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleRelease
```

Windows PowerShell 使用：

```powershell
.\gradlew.bat :app:assembleDebug
.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleRelease
```

如需检查 Release 变体，用 Wrapper 运行 `:app:lintRelease`。
调试阶段可单独运行 `:app:testDebugUnitTest`。正式发行使用[通用包构建流程](RELEASING.md)，先验证兼容模块，再嵌入通用包。

| 构建类型 | APK 输出路径 |
| --- | --- |
| Debug | `app/build/outputs/apk/debug/app-debug.apk` |
| 未配置签名的 Release | `app/build/outputs/apk/release/app-release-unsigned.apk` |
| 已配置签名的 Release | `app/build/outputs/apk/release/app-release.apk` |
| 公开发行的 Universal | `app/build/outputs/apk/universal/app-universal.apk` |

### Release 签名

将 [signing.properties.example](signing.properties.example) 复制为
`keystore/keystore.properties`，填写自己的密钥路径、别名和凭据。
密钥路径相对于仓库根目录；没有该配置文件时，Release APK 不签名，签名后才能安装。

请私下备份并保护自己的密钥和 `keystore/keystore.properties`。
覆盖更新同一个已安装应用需要使用相同的签名密钥。项目公开的发布证书指纹为：

```text
SHA-256 21:ED:E4:0E:2C:F1:8C:30:C1:9C:B4:1F:89:C0:F6:18:3B:78:05:3E:56:74:26:50:E7:14:CD:E2:A7:26:25:3C
```

### 源码结构与适配机制

| 路径 | 用途 |
| --- | --- |
| `app/src/main/java/io/github/meiyongai/toki/` | 模块入口、Hook、配置与 Compose 界面 |
| `app/src/main/res/` | Android 资源与翻译 |
| `app/src/main/resources/META-INF/xposed/` | Xposed 模块入口、API 要求与作用域 |
| `app/src/main/resources/toki-host-rules.tsv` | 宿主代码指纹规则 |
| `app/src/test/java/io/github/meiyongai/toki/` | 单元测试及资源、布局测试 |

<details>
<summary>功能安装与方法查找行为</summary>

Toki 按启动时的配置选择要安装的功能。全部主功能关闭时，保留会话诊断，
不安装业务 Hook 或启动适配扫描。SIM、语言、时区、GPS、下载路径调整、状态栏和时长提示
不需要符号扫描；无水印下载需要适配选源方法。保留的进度条子选项或地区预设不会单独启用其主功能。

官方宿主构建统一按实际代码指纹与成员契约匹配，
不按版本号或下载渠道选择适配分支；代码不匹配时会报告适配失败。

</details>

## 参与贡献

请通过 [GitHub Issues](https://github.com/w0201a/Toki-Subtitle/issues/new/choose)
提交错误报告和功能建议，也可以加入[字幕版 Telegram 群组](https://t.me/Toki_Subtitle)交流。

反馈问题时，请提供：

- Toki 与 TikTok 版本，以及 TikTok 下载渠道。
- Android 版本、设备型号和使用的 Toki LSPatch 或 LSPosed 版本。
- 复现步骤、相关设置、预期结果与实际结果。
- 方法查找是否完成、功能状态及相关 LSPosed 日志；闪退时提供同一次启动的崩溃日志。

分享日志或截图前请移除个人信息，按 Issue 模板填写，不上传 TikTok APK 或宿主反编译源码。

欢迎提交 Pull Request。请说明要解决的问题、修改后的行为和验证方式。
提交前运行单元测试和 Lint；涉及文档所述行为时同步更新中英文 README，
不要提交构建产物、本机 SDK 路径或签名凭据。

## 支持开发

如果 Toki 对你有帮助，可以通过 [Ko-fi](https://ko-fi.com/meiyongai)
或[支付宝](https://github.com/MeiYongAI/Toki/blob/main/app/src/main/res/drawable-nodpi/alipay.jpg)支持开发。
以上为原作者 MeiYongAI 的赞助渠道，保留供自愿支持原作。

字幕版由 154Er 与 Gi-Ai154M 维护，可在首页「赞助字幕版开发」中选择[微信支付](app/src/main/res/drawable-nodpi/sponsor_wechat_154er.jpg)或[支付宝](app/src/main/res/drawable-nodpi/sponsor_alipay_154er.jpg)。所有赞助均为自愿，不影响功能。

<details>
<summary>USDT · TRC20 / Tron</summary>

`TXoTeZLpbQdn4wZF51858bC3zCwS822HbB`

仅使用 TRC20（Tron）网络，转账前请核对地址与网络。

</details>

## 免责声明

Toki 是独立项目，与 TikTok 或字节跳动不存在隶属或背书关系。
本模块会修改应用行为，按现状提供，不保证兼容性、稳定性或账号安全。
使用风险由用户自行承担，请遵守适用法律及平台条款。
尊重创作者权益，仅在获得许可后下载或再利用内容。

## 许可证

原作者 Copyright © 2026 MeiYongAI；字幕版贡献 © 2026 154Er 与 Gi-Ai154M。本项目采用 [MIT 许可证](LICENSE)，
依赖许可与致谢见[第三方声明](THIRD_PARTY_NOTICES.md)。
