# Toki 字幕版 2.1.80（200）

## 安装与升级

本次只提供一个安装包 **Toki-Subtitle-2.1.80-universal-release.apk**，附带 **SHA256SUMS-2.1.80.txt** 供校验。升级前建议导出设置。签名不一致时，先核对安装来源，避免卸载导致数据丢失。

- **免 Root**　请配合 [Toki LSPatch](https://github.com/w0201a/Toki-LSPatch/releases/latest) 使用，按管理器说明配置目标 TikTok 和外部模块。已使用外部模块的用户可原地更新独立 Toki。旧版内嵌模块需要单独更新。
- **Root**　在支持 libxposed API 102 的 LSPosed 中启用 Toki，将实际使用的 TikTok 加入作用域。

重新打开 TikTok 后，在 Toki 首页核对实际加载的版本。

## 自 v2.1.66（186）以来的变化

- **离线评论**　离线视频页和设置详情分别显示原文、翻译与媒体进度。缺页和丢失的媒体可单独补齐。重读本地缓存不消耗网络重试次数。主评论到达末页但数量不足时保留「部分完成」。
- **评论翻译**　折叠的长评论可按完整原文翻译，部分漏译的评论和回复会在可见时限次补译。常规离线评论引擎分开记录翻译轮换位置与失败后的等待时间。遇到反复失败的评论，后面的评论仍有机会先译。切换目标语言后，旧任务不能回写新语言的完成或重试状态。
- **播放控制**　在「播放控制 → 视频音量」手动开启「平衡视频响度」。播放器可复用同一视频的预加载响度数据，保留静音和系统音量。开启「关闭 HDR 播放」后，更多选流和预加载环节会优先选择可用的 SDR 片源。
- **保存与下载**　在下载设置里分别选择视频和图片目录。「自定义保存文件名」提供六个可编辑模板和实时预览。优化可用片源的清晰度选择。在允许保存的分段图集中，可从分享或长按菜单的保存操作旁查找「合并全景图」。
- **页面内部净化**　「隐藏猜你喜欢」增加对搜索历史下方独立推荐卡片的识别。视频页调整了「转发给粉丝」与特效入口的识别，转发人头像仍可单独控制。
- **更新提醒**　打开 Toki 或已加载模块的 TikTok 时检查正式版更新。「本次更新不再提醒」只跳过该版本。点击 Toki 首页版本号仍可手动检查，下载与安装由用户决定。

## 验证范围

单元测试共 2059 项，通过 2055 项，跳过 4 项。界面测试在同一进程连续运行时曾超时，按类分进程复测后全部通过。跳过项包括 1 项需要私人存档的迁移测试及 3 项依赖 Android 原生媒体读取器的测试。后 3 项在手机上用合成样本单独补测，2 项通过，分片 MP4 合并失败。已核对两种构建产物的签名和内置模块。在一台已配置外部模块的免 Root 设备上，从 192 升级到 200 后，TikTok 47.6.3 加载了新版，145 个净化开关的设置值、请求值和生效配置一致。收件箱的 8 行之间未见多余间距。搜索页保留了历史区，10 条热榜均未显示，独立推荐卡只观察到零高度容器。离线内容中仍有主评论已到末页但数量不足的情况。仍需在 Root 设备和更多实际内容中分别核对显示、播放和下载效果。

## 使用限制

**离线视频导出**　同一台 Android 10 手机上，普通 MP4 与音频合并后能完整回读。系统读取器对同一短片的 6 种分片 MP4 封装均未返回视频样本。遇到这种情况，Toki 会停止导出，避免保存空视频。

「下载 → 离线视频 → 多线程下载与翻译」默认关闭。开启可能增加流量、发热和耗电。实际速度和评论完整度取决于网络、服务限流与可用内容。缺少响度数据时维持原音量。纯 HDR 片源和已有缓存仍可能以 HDR 播放。偏色、色条、离线字幕、部分漏译和动态菜单仍需按设备、加载方式及具体内容核验。转载他人内容前请取得授权。

## English

**Toki Subtitle 2.1.80 (200)** ships as one APK, **Toki-Subtitle-2.1.80-universal-release.apk**. Verify it with **SHA256SUMS-2.1.80.txt**. Export your settings before upgrading. If signatures differ, check the installation source before uninstalling.

- **Rootless** Configure TikTok and the external module in [Toki LSPatch](https://github.com/w0201a/Toki-LSPatch/releases/latest). Existing external-module users can update Toki in place. Older embedded copies require a separate update.
- **Root** Enable Toki in LSPosed with libxposed API 102 support and select the TikTok app you use.

Reopen TikTok and check the loaded version on the Toki home screen.

### Changes since v2.1.66 (186)

- **Offline comments** now show separate progress for originals, translations and media. Missing pages and media can be retried individually. Local reads preserve network retries. If the final page leaves a shortfall in top-level comments, the job stays partially complete.
- **Translation** can use the full text of collapsed comments and retry missed translations while a row remains visible. The standard offline engine tracks queue position separately from retry delays so later comments can proceed when one repeatedly fails. After a language change, stale jobs cannot update completion or retry status for the new language.
- **Playback** adds optional loudness balancing under Playback controls → Video volume. It can use measurements from a preloaded copy of the same video while preserving mute and system volume. Disabling HDR gives SDR sources priority in more playback and preload paths.
- **Download settings** add separate video and image folders, six editable filename templates, a live preview and improved quality selection. Look for the panorama option next to Save in the share or long-press menu of eligible galleries.
- **Page cleanup** recognizes more suggestion cards below search history, repost prompts and effects. Reposter visibility remains separately configurable.
- **Update notices** appear when opening Toki or a TikTok instance with Toki loaded if a stable update is available. You can skip that version or check manually by tapping the version on Toki’s home screen. Installation stays manual.

### Verification

Of 2059 unit tests, 2055 passed and 4 were skipped. After timeouts in a shared process, all Compose tests passed in separate processes. One skipped test requires a private archive and three require Android media extraction. Two of those three passed on the phone with synthetic samples. The fragmented MP4 merge failed. Both build variants and the embedded module were checked. On one configured rootless device, TikTok 47.6.3 loaded the update from build 192 to 200. All 145 cleanup settings matched across the app, the request and the active configuration. The eight visible inbox rows had no extra gaps. Search history remained visible while ten trending rows were hidden. Only an empty, zero-height container was observed for the separate suggestion card. Some offline comment lists still fell short of the reported count on their final page. Root devices and playback, download and display behavior across more content still need separate testing.

### Limitations

**Offline video export** On the Android 10 test phone, a standard MP4 merged with audio and passed readback. The system extractor returned no video samples for six fragmented MP4 variants of the same short clip. Toki stops the export in that case to avoid saving an empty video.

Parallel downloads and translation are off by default under Downloads → Offline videos. Enabling them can increase data usage, heat and battery drain. Speed and completeness depend on network conditions, service limits and available content. Loudness stays unchanged without measurements. HDR-only and cached videos may still play in HDR. Color shifts, banding, offline subtitles, missed translations and dynamic menus still need content-specific checks on both setups. Obtain permission before reposting someone else’s work.
