# Toki 字幕版 2.1.66（186）正式版

**免 Root 用户请配合 [Toki LSPatch](https://github.com/w0201a/Toki-LSPatch/releases/latest) 使用。** 单独安装 Toki 不会让 TikTok 加载模块。已配置好 Toki LSPatch 的用户可原地更新独立 Toki，重新打开 TikTok 后到 Toki 首页核对加载版本。Root 用户继续使用 LSPosed，并检查目标应用的作用域。

下载 **Toki-Subtitle-2.1.66-universal-release.apk** 即可。这个通用包同时包含两种模块入口。管理器需单独准备。请先导出设置，签名不一致时请勿直接卸载清除数据。

## 相比上一个正式版 v2.1.23（143），新增了什么

- **在 Toki 里管理 TikTok**。从独立 Toki 首页打开控制面板，可以启动选定的 TikTok。获得 Shizuku 授权后还可以结束或重启它。重新适配时能分别看到配置同步、应用回应和扫描进度，重新打开窗口也能找回本次请求。
- **按组件设置渐隐**。在视频页布局里为支持透明度的组件分别设置 1 至 30 秒的渐隐时间，最低透明度沿用该组件的设置。触摸画面或换视频后重新显示。
- **按页面精细隐藏**。在「页面内部净化」中可分别处理视频页的「转发给粉丝」与「谁转发了此视频」、搜索热榜与推荐词、收件箱推荐账号与提示横幅。打开「新增入口检测」可查看记录，对可独立识别的入口选择隐藏或恢复。未知项目默认保留。
- **字幕跟随当前视频**。展开评论时字幕随播放器缩放和移动，在当前视频内置顶。使用原生字幕样式时也可以保留字体、颜色、背景和位置设置，按方向锁允许的方向拖动。
- **逐条查看评论译文**。主评论和回复在完整翻译后显示「已翻译」，复制正文时不会附带标记。可以逐条切回原文，保留其他行的显示选择。
- **多线程下载与翻译**。在「下载 → 离线视频」手动开启后，多个视频的评论、回复、字幕和翻译可以并行准备。默认关闭。开启可能增加流量、耗电和发热，实际速度还受网络、播放器和服务限流影响。
- **合并全景图**。在支持保存的图集分享面板中，找到保存操作旁的「合并全景图」，选择 2 至 35 个分段，按原顺序等高横拼为 JPEG。原生保存功能保留。部分菜单在此版仍可能没有该入口。

## 从 2.1.23 到 2.1.66 的历史修复

- **主页与设置**（2.1.24、2.1.32、2.1.47、2.1.59）。将 TikTok 实际加载状态与框架连接分开显示，减少已加载却显示未激活的误判。整理更新与诊断入口，缩小开关的点击区域，点击标题和说明可进入设置。
- **字幕和播放**（2.1.26 至 2.1.35、2.1.47、2.1.49、2.1.61、2.1.66）。处理原生与自定义样式交替、换片残留、空白帧后旧句重现和长按中断。修正隐藏状态栏导致的顶部留白。关闭 HDR 后，在可识别的选流环节优先使用可用的 SDR 片源。
- **评论翻译**（2.1.31、2.1.35、2.1.48、2.1.51、2.1.63、2.1.65）。修正关闭自动翻译后仍发起翻译、逐条切回原文影响其他行、原文被误当成译文和列表复用时漏显示等情况。失败分段可延迟补译，去掉重复的「查看原文」文字。
- **离线视频和评论**（2.1.38 至 2.1.47、2.1.55 至 2.1.57、2.1.64、2.1.66）。修复离线长按菜单无法打开、翻页重复、回复统计偏差和暂停后重试等问题。已有本地字幕可在断网时继续查找。批量任务减少重复解析、请求和磁盘写入，让其他视频先获得处理机会。
- **页面净化**（2.1.33 至 2.1.37、2.1.48 至 2.1.54、2.1.58 至 2.1.62）。调整收件箱推荐横排、列表留白、搜索推荐短暂闪现、转发提示和部分特效入口的识别，保留消息和搜索历史。
- **评论贴纸**（2.1.59、2.1.63）。正文和贴纸同时存在时，保留翻译和贴纸保存操作。补充动画解码回退，修复部分 WebP 动图转换失败。离线缓存中的贴纸也可导出。
- **播放控制变更**。移除了「两侧长按变速与倒放」，保留普通倍速、原生长按加速和下滑锁定。

## 验证范围与已知问题

本版通过 1,066 项回归测试，另有 1 项依赖私有样本的测试跳过。两个构建变体均通过编译、打包和验签。在已配置 Toki LSPatch 的免 Root 验证机上，已确认从 185 原地升级到 186、TikTok 47.6.3 加载新模块并读取配置。

这次验证未覆盖所有设备、Root 环境及全部开关。部分视频仍可能出现 HDR、偏色或色条。部分评论漏译、离线字幕缺失、批量缓存较慢，以及动态下发的特效、转发组件和部分图集菜单仍有反馈。详见[逐版记录](https://github.com/w0201a/Toki-Subtitle/blob/v2.1.66/CHANGELOG.md)。

## English

**Rootless users need [Toki LSPatch](https://github.com/w0201a/Toki-LSPatch/releases/latest).** Root users can continue using LSPosed. Install the single Universal APK, reopen TikTok and check the loaded version in Toki.

Since v2.1.23, this release adds app controls, per-component fading, page-specific visibility controls, entry discovery, player-relative subtitles, translation badges, optional parallel offline preparation and panorama export. Cumulative fixes cover subtitle transitions, original-text selection, offline menus, comment paging, sticker conversion, activation reporting and layout spacing.

An in-place upgrade was verified on a configured rootless setup with TikTok 47.6.3. Root coverage and device-specific behavior remain unverified. Some downloads, translations, HDR playback, dynamic controls and gallery menus can still vary by device or content.
