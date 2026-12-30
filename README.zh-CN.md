# Toki

## Toki 字幕版 2.1.66（186）正式版

**免 Root 用户需要配合 [Toki LSPatch](https://github.com/w0201a/Toki-LSPatch/releases/latest) 使用。** Root 用户继续使用 LSPosed。下载[通用安装包](https://github.com/w0201a/Toki-Subtitle/releases/download/v2.1.66/Toki-Subtitle-2.1.66-universal-release.apk)，安装后重新打开 TikTok，在 Toki 首页确认实际加载的版本。管理器单独提供。

[相比 2.1.23 的新增功能与历史修复](RELEASE_NOTES_2.1.66.md) · [文件校验](SHA256SUMS-2.1.66.txt) · [完整更新记录](CHANGELOG.md)

本版支持组件独立渐隐、新增入口检测、字幕跟随播放器、评论逐条切换原文、可选多线程下载与全景图合并。已在配合 Toki LSPatch 的免 Root 设备上核对原地升级及 TikTok 47.6.3 加载。兼容范围和已知问题见发行说明。

## 历史开发记录 · Toki 2.1.29 /149

主评论和回复完整翻译后会在正文旁显示「已翻译」，复制和缓存仍使用纯正文。字幕根据播放器的可见范围定位，连续换片时跟踪正在播放的视频以维持状态栏隐藏。新版本仍待真机验收。

本源码快照是本地开发候选。字幕会话现在统一管理原生字幕渲染器、Toki 独立绘制层、播放时间轴回退、换片和迟到的原生帧，避免 TikTok 原生样式与 Toki 样式反复抢回。字幕拖动和长按设置仍在播放页内处理。TikTok 更新后出现的未知屏蔽入口会保持原生显示并记录为待审查新增项，不猜测其含义，也不自动隐藏。

同一播放页面的字幕换行、缩短或暂时空白时，长按仍会继续计时。在屏蔽页打开新增入口检测，使用相关菜单后点刷新，也会复查近期先创建后填充的侧栏菜单。个人页首次读到的菜单编号作为比较基线。实际播放、拖动、长按、关闭恢复和网络新增菜单仍需真机验收。现有正式版的 Root 限制仍然有效。

## 历史正式版 2.1.23 /143 — 当时需要 Root

> **此版本无法在无 Root 环境下使用，需要 Root 并通过 LSPosed 加载。** 当前无Root注入问题未解决，管理端显示已激活不代表功能可用。

[下载正式版](https://github.com/w0201a/Toki-Subtitle/releases/tag/v2.1.23) · [发行说明](RELEASE_NOTES_2.1.23.md) · [完整更新日志](CHANGELOG.md)

新增：首次打开及此后每月一次的正式更新检查、每个新版只提示一次、手动检查、新功能与Bug修复说明。无更新或自动检查失败不弹窗，不后台下载或自动安装。检查只在打开独立Toki时进行，不唤醒TikTok。首页展示Root限制，可手动查看本版更新说明。

包含此前字幕空展开帧恢复、评论读取索引、配置确认及本体连接恢复修复；它们不构成无Root恢复声明。正式包使用既有正式证书，不能直接覆盖不同签名的Debug版；不要为安装删除配置和缓存。用户已授权本次验证后上传，测试和产物核验结果在状态文档单独记录。

验证：全量1441项0失败（3项既有环境跳过）、更新交互37项通过；正式证书连续性／内外R8／不可调试／对齐已核验。真实Root设备的全功能验收与构建验证分开记录。


已发布：2026-11-08 16:08（日本时间），三个附件公开下载SHA256与本地一致；应用更新解析器已识别公开v2.1.23及更新说明。


## 历史修复记录：2.1.22-debug /142（非当前正式版）

最新范围只允许更新 **Toki 本体**，不再修改、重打包或替换 LSPatch／TikTok，不另装测试软件。此次修复 Toki 进程重建后遗漏的连接恢复：主动调用现有管理器的 companion pull 接口，有限重试、后台调用及绑定释放；配置事务确认与Binder连接分开，保存用户原设置。首轮57项及全量1404项回归0失败（全量3项既有环境跳过），统一APK已校验并仅覆盖Toki；设置及宿主／管理器APK哈希未变。Toki进程重建恢复连接已实测，但完整宿主启动仍在模块分发前报Kotlin错误，视频仍不可用，全部功能尚未验收。

管理端显示激活不等于宿主加载或功能可用；用户反馈相同安装下状态反复、实际始终无法使用。目标仍为无Root全部功能与Root模式一致，并验证以后Toki升级，而非只显示绿色。此前框架／专用宿主包只保留历史证据，不作为本轮安装建议。详见[无Root调查和当前边界](docs/NO_ROOT_DIAGNOSTIC_ZH.md)。

## 历史Toki模块修复：2.1.21-debug／141

本轮**只修改Toki**，不改TikTok或LSP。已修当前原生字幕EXPANDED空帧后丢失异步下一句监听，并移除评论逐行绑定时重复扫描全回复；旧140先复现失败，修复后12项定向回归全过。本地／CI全量1370项0失败，本地3／云端4项环境跳过；同签名独立Toki模块APK已构建校验。原播放场景、实际联网吞吐和无Root设备仍不能据此宣布已修好，现场140仍有network=-2223请求失败。此前框架实验仅是历史记录，不再代替Toki交付。

## 历史框架实验（不作为当前安装建议）

本轮不再交付专用TikTok。修复已接入LSPatch正常构建任务：框架loader生成时隔离Kotlin依赖，管理器与CLI统一消费该产物；无需按TikTok版本写固定DEX偏移。完整实现和源码锁定保存在`integrations/lspatch-kotlin-isolation/`。

- LSPatch／Vector固定源码构建成功，203项Gradle任务完成；loader／metaloader／管理器／CLI由源码构建，四ABI原生库复用经核对的487／core7306二进制，没有伪称原生部分重编。8项构建工具回归通过，异常输入使打包停止，未隔离原始DEX不进入分发资产。
- 通用测试管理器`Toki-LSPatch-KotlinFix-test.1.apk`与通用补丁器`Toki-LSPatch-KotlinFix-test.1.jar`已产出；管理器签名／16KiB对齐、四ABI与两种交付相同loader校验通过。
- 新管理器使用独立包名`io.github.meiyongai.toki.lspatch`，实际与原管理器并存安装并启动；未卸载、迁移或清除原管理器数据，未自动授予Shizuku。它是debug签名测试版，不冒充上游正式包或原证书更新。
- 两个独立合成应用（旧Kotlin／无Kotlin）经同一通用引擎生成补丁，集成模式与管理器模式共4次Android13实机启动均进入测试模块。管理器模式仅在新测试管理器数据库为两个合成包添加作用域，使用run-as，没有su／原TikTok／旧框架作用域／网络修改。手机系统本身有Root，所以不冒充全新无Root华为验收。
- 干净API29软件模拟器已另行尝试两次，因本机无虚拟机加速未能完成启动；已请求正常关闭测试实例并保留AVD／日志，不把环境准备冒充验证通过。
- **报告华为API29及Toki实际字幕／评论功能仍未端到端验收。** 新测试管理器不会自动接管旧`org.lsposed.lspatch`绑定的宿主；现有用户的安全迁移和正式签名升级路径必须单独设计，不能让用户卸载／清数据。新用户可使用同一通用框架与独立Toki模块正常配置，不再交出私有TikTok逐包二次修改。

## 无 Root 交付方向纠正（2026-11-08）

**Toki面向多人分发。某个用户的已补丁TikTok再次改包，不是Toki的正式兼容方案，也不是完成标准。**

- 正式交付对象仍是独立Toki模块APK；其他用户不应被要求把自己的TikTok发给维护者逐包修改，也不应安装维护者二次打包的专用宿主APK。
- 本地`TikTok-47.4.16-LSPatch487-KotlinFix-cover-test.apk`降为隔离问题的诊断实验，不推荐安装或对外分发，不作为修复完成的依据；原文件和实验记录保留，未删除或撤回任何用户文件。
- 本轮新报告的明确阻断在Vector初始化、Toki入口之前。该层故障不能通过Toki加载后的Hook自救，必须由可复用的LSPatch／Vector加载流程修复，或经验证兼容的框架版本解决，不能伪装成仅更新Toki即可恢复。
- 可复用修复应在框架构建／加载器生成时隔离框架自带Kotlin依赖，供正常补丁流程统一使用；不再以某个TikTok的classes62.dex固定偏移补丁为交付。
- 多人分发的验收需包括：通用构建可复现、签名／升级路径明确、标准无Root安装流程、不同用户／宿主版本／Android版本独立端到端测试，以及Toki字幕／评论等功能实际验证。当前只完成过独立ART机制重放和Toki本地／CI构建；**通用无Root方案仍未完成**。
- 不自动安装框架，不要求卸载／清数据，不发布用户提供的TikTok或由其派生的完整宿主包；不因停止错误交付路线而删除旧证据。

## 历史源码／构建：2.1.20／140（未公开发布，真机未验收）

已构建字幕异步原生文本观察、评论窗口外侧收起和公平调度索引优化。本地／CI全量1365项0失败，本地3／云端4项环境跳过。新无Root报告是Vector在Toki入口前的Kotlin冲突；准确487隔离loader已在独立Android13 ART中复现并避开同一错误，但不是可安装管理器或华为API29完整修复。随后收到的当前47.4.16包已确认是Manager模式；本地已生成同包名／版本／证书的覆盖测试候选并通过独立签名和对齐校验，管理器配置及原应用数据字节保留。候选未安装，华为API29仍待验收，不要求卸载／清数据。详见[无Root定位与边界](docs/NO_ROOT_DIAGNOSTIC_ZH.md)。

字幕版联合创作：**154Er · Gi-Ai154M**。本署名对应本地字幕版的功能改进与维护，原项目作者及许可证信息保留。

## 源码继续推进：2.1.19 /139（尚未公开发布）

缺省评论额度统一200主评论／1000回复／每串15，显式333等设置及全部旧数据保留；新增迁移来源关联，防止本机scope合并、重启或重新统计漏报坏页。138、139均已补完本地测试／lint／统一包验证；139云端CI也已成功，1360项0失败（本地3／云端4项环境跳过），49项定向回归无跳过。新包未安装／未公开发布。当前没有ADB设备，报告华为无Root和字幕完整播放场景尚未端到端验收。源码同步、构建完成和公开发布分别记录，不把它们混为完成。详见[源码与包体验证状态](docs/SOURCE_STATUS.md)。

## 历史测试预发布：2.1.17-debug /137

[下载2.1.17测试版](https://github.com/w0201a/Toki-Subtitle/releases/tag/v2.1.17-debug) · [连续更新日志](CHANGELOG.md) · [当前功能状态与验证范围](docs/FEATURE_STATUS_ZH.md) · [无 Root 报告定位](docs/NO_ROOT_DIAGNOSTIC_ZH.md)

本次补齐此前停在2.1.1的GitHub源码与版本记录，不把本地中间包当成已发布的稳定版。补丁位仍然**满100进1**：2.1.99→2.2.0；此前本地127～135误标2.2.x，完整对照见更新日志，旧文件保留。

- **评论缓存与阅读**：统一SQLite事实仓库、可恢复公平队列；主评论、总回复及每串回复独立配额；本机缓存不绑定登录账号。回复有缩进/标识，连续本地滚动，缺译文和媒体保留真实状态。
- **翻译并发**：最多4个不同视频并行，同一视频最多1项在途；原文和媒体仍单请求，不让当前打开视频插队。正文领取/提交改为单条读取和事务增量统计，避免每条都重算全视频。
- **字幕**：原生字幕与可靠时间轴共用页面内单显示层，按播放进度换句、空档隐藏、暂停保留；保留字体/拖动设置。真实单/双行锚点及暂停已有采样，不等于全部场景完成。
- **无 Root 修复**：报告中的失败功能重复注册可导致宿主启动崩溃；本版保留错误并隔离失败功能。框架状态按连接对象归属处理，过期Binder死亡不能覆盖新连接，真正断连仍明确显示。
- **已验证**：本地全量1344项0失败、3项原生MP4环境跳过；云端全量1344项0失败、4项环境/私有fixture跳过，测试/lint/统一包CI已成功。914项源码检查和598份生产输入无漂移；389项既有文案回退积压及lint警告仍保留。连接手机上已有样本主评论333/333、回复1000/1000、每串15、译文1286/1286、媒体114/114。
- **未完成的验收**：报告来自宿主47.4.16的API29华为，当前ADB是宿主47.6.3的Android13设备；华为无Root端到端未复测，不能承诺全部功能兼容。接口覆盖不足的视频仍标部分完成；未对当前手机切换网络做断网验收。

正确版本的外层APK与内嵌载荷均已重新构建，并通过版本/CRC/签名/16KiB对齐/入口/提供者核验，597份生产输入无漂移。136校验包保留GitHub草稿，137已通过本地和云端构建校验并作为测试预发布提供；当前ADB无设备，137未做新真机验收，不代替报告华为端到端实际验收。下方2.0.51是独立历史正式版，不代表本轮开发修复的版本或状态。

## 2.0.51 正式版

[下载正式签名统一 APK](https://github.com/w0201a/Toki-Subtitle/releases/tag/v2.0.51) · [逐版更新日志](CHANGELOG.md)

- 修复字幕重复、位置异常、预读会话抢占和轨道缓存失效；用户已确认 2.0.49 字幕修复。
- 视频显示新增填充、自动黑边识别裁切和 100%–150% 手动放大；另提供直播上下滑切换限制。
- 优化从 TikTok「设置」打开 Toki 的注入设置，进入后直接显示功能列表。
- 新增「评论贴纸下载」：开启并重新打开 TikTok，长按贴纸评论保存原图／动图，默认保存至 Pictures/TikTok/Stickers 或自定义图片目录。

原生字幕渲染默认启用；如需 Toki 自定义字幕与预翻译，请在字幕设置选择「自定义」并开启作品翻译。预翻译只适用于已加载且可读取字幕轨的视频，缓存仅在当前 TikTok 进程内保留。自动裁切、直播限制及贴纸下载仍需更多真机反馈；部分新增文案回退英文。

正式包包含 Root／免 Root 两套入口，沿用正式证书并关闭内外两层调试、启用 R8 与资源裁剪。**正式签名与 Debug 签名不同，不能直接覆盖 Debug 安装**；发布过程不会卸载应用或清除数据。2.0.45–2.0.50 每次小更新均保留在更新日志。

## 2.0.44 更新

[下载已签名统一安装包](https://github.com/w0201a/Toki-Subtitle/releases/tag/v2.0.44) · [中文 / English 更新说明](CHANGELOG.md)

- 隐藏顶部栏目后横滑会跳过该页，新增 TikTok Minis 首页侧栏净化开关。
- 从 Toki 顶栏或 TikTok 内嵌设置选择界面语言，默认跟随手机系统语言。
- 每批 5 个视频预翻译可获取的完整字幕，保留最多 100 个已完成视频；已看视频间隔一批后才按 5 个一组释放并补充，保留最近看过的一批和尚未观看的缓存。
- 增加播放时间轴字幕显示，补偿原生字幕帧未到达的情况，并修复进度条播放淡出处理。

字幕缓存保存在当前 TikTok 进程内，重启后重新预读；提前翻译需要宿主已经加载可读字幕轨。真机核对使用 TikTok 47.4.16，100 个缓存上限和补充顺序由本地回归验证。部分新增界面文案仍回退英文，`SubtitleMenu` 独立适配失配仍存在。完整验证范围见[中英文更新记录](CHANGELOG.md)。

## Toki 字幕版

此仓库是基于 [MeiYongAI/Toki](https://github.com/MeiYongAI/Toki) 的字幕版衍生项目，采用 MIT 许可证。原项目介绍、原作者署名及上游社区链接保留；下载和反馈入口使用字幕版仓库。

- 字幕拖动开关、水平与垂直方向独立锁定。
- 播放清屏时显示字幕，优化翻译调度和视频预读。
- 评论投票题目与选项翻译、长文案分段翻译及最终布局显示。
- 首页展示联合署名，并提供微信支付／支付宝赞助码选择与原图保存。

默认只构建 Debug：`./gradlew :app:assembleDebug`。运行环境需要 Android SDK 37、Build Tools 37.0.0 和 JDK 21 或更高；Windows 使用 `gradlew.bat`。需要在 LSPosed 中启用模块并勾选 TikTok，或使用兼容的免 Root 注入环境；宿主内部接口有版本差异，当前真机核对包括 TikTok 47.4.16。正式分发采用[发行指南](RELEASING.md)中的已签名统一包。

从 2.0.16 Debug 起，字幕扩展会在宿主更新后自动检查实际代码并在后台重新适配。扫描完成后在当前进程自动应用，切换视频刷新已有内容，普通用户无需连接电脑；后续启动复用匹配缓存。混淆名称改变而结构仍一致时可自动解析；找不到唯一匹配时只停用相关扩展，并在功能状态中记录原因。另外通过投票桥接绑定、字幕帧到渲染器调用和标题视频字段写入关系识别变化入口；无关方法变化时仍独立验证实际使用的成员。宿主彻底更换实现仍可能需要更新模块；这不代表已实测所有新版本。GitHub 默认只构建 Debug，Release 需手动明确选择。

2.0.18 Debug 增加手机端业务引用分析，并独立适配翻译请求、订阅和字幕渲染。更新或降级后若功能异常，可在 Toki「功能状态」中点击「重新检测适配」，完全关闭并重开 TikTok，等待手机完成检测。此操作不需要电脑或清除应用数据。部分失败会保留其他已验证通路；如果内容未刷新，可切换视频。手机正常但投屏黑屏时，可开启「允许投屏和截图」并重开 TikTok；该开关默认关闭。

赞助完全自愿，不影响功能使用。可在首页打开「赞助字幕版开发」，选择微信或支付宝并保存原图扫码。收款码作为应用公开资源随源码发布。

[最近更新](CHANGELOG.md) · [问题与修复记录](docs/ISSUES_AND_FIXES.md) · [链接说明](docs/LINKS.md) · [发行流程](RELEASING.md)

此仓库仅发布应用源码、构建脚本和必要资源；不包含签名密钥、设备诊断、真机截图或 TikTok APK／反编译文件。

<img src="https://raw.githubusercontent.com/MeiYongAI/Toki/main/docs/assets/toki.svg" align="right" width="96" height="96" alt="Toki 图标">

面向 TikTok 的 LSPosed 模块，让 TikTok 更合你的使用习惯。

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

**2.1.23 需要 Root，不应按旧的 LSPatch／无 Root 实验流程安装本版本。正式 APK 与 Debug 签名不同；不要通过卸载或清数据来强行覆盖。**

已验证的构建直接使用内置适配结果，首次启动无需查找。其他构建使用原生方法查找，2.0.16 Debug 在完成核对后自动应用。

## 使用条件

| 条件 | 支持范围 |
| --- | --- |
| Android | Android 9（API 28）及以上 |
| Root | **本版本必须具备；无法在无 Root 环境下使用** |
| 框架 | 已正常运行且支持 **libxposed API 102** 的 LSPosed |
| TikTok | 官方客户端；已适配版本：**47.1.4**、**47.0.3**、**46.8.3** |
| 模块作用域 | `com.zhiliaoapp.musically` 或 `com.ss.android.ugc.trill` |

Toki **目前仅支持官方版 TikTok**，不支持或适配 TikTok Central 等第三方修改版。

Toki 需要框架才能对 TikTok 生效。表中版本是既有基础适配范围；字幕扩展主要在 47.0.3 验证。其他版本可尝试自动结构适配，尚不作为实机兼容保证。
不同下载渠道的构建可能包含不同代码，因此版本号相同也不代表所有功能
都能正常使用。

### 启用模块

1. 从 [Releases](https://github.com/w0201a/Toki-Subtitle/releases/latest) 下载并安装 Toki APK。
2. 在 LSPosed 中启用 Toki，并在模块作用域中勾选已安装的 TikTok。
3. 打开 Toki，检查首页的激活状态，并选择需要启用的功能。
4. 强行停止 TikTok 后重新打开。如果出现方法查找窗口，请等待完成；
   2.0.16 Debug 成功后自动应用功能，点击「知道了」关闭提示，切换视频刷新已有内容。

## 使用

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
| 信息流过滤 | 跨视频列表过滤广告，包含作者主页。推荐页支持过滤直播、图文、标记为 AI 生成的视频与照片、话题及创作者推荐卡片，按关键词、作者、时长、播放量和点赞量筛选，并阻止离线视频插入。 |
| 页面布局净化 | 顶栏、底栏、视频页面独立隐藏控件，包括金币奖励、活动卡片、停止连播按钮，并支持控件透明度调整。 |
| 播放控制 | 自定义倍速、自动清屏、全屏播放、进度条设置与跨视频页面的自动连播增强。 |
| 媒体与工具 | 优先使用无水印下载地址、自定义保存目录、音频限制处理、翻译选项，以及评论原文或译文复制。 |
| 区域设置 | 在 TikTok 内伪装地区、SIM 卡、语言、时区与位置，显示作者地区。 |
| 便捷管理 | 功能状态查看、配置导入导出、自动查找适配方法，以及 57 种界面语言选项。 |

## 常见问题

### 方法查找完成后如何生效

2.0.16 Debug 查找成功后自动应用已核验的功能；关闭提示并切换视频即可刷新已有内容，无需再次重启或连接电脑。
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

检查 Toki 是否已启用、LSPosed 作用域是否勾选了正确的 TikTok 包，
以及 Toki 中对应功能是否开启。按功能状态页提示重启；
如果适配失败，反馈时请注明 TikTok 版本和下载渠道。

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
Release 构建启用 R8 和资源压缩。

| 构建类型 | APK 输出路径 |
| --- | --- |
| Debug | `app/build/outputs/apk/debug/app-debug.apk` |
| 未配置签名的 Release | `app/build/outputs/apk/release/app-release-unsigned.apk` |
| 已配置签名的 Release | `app/build/outputs/apk/release/app-release.apk` |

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
- Android 版本、设备型号和 LSPosed 版本。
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
