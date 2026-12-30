# 链接去向说明

字幕版是原项目的衍生版本。原作者 **MeiYongAI** 的仓库和历史记录继续保留；字幕版自己的下载与问题反馈使用本仓库入口。

此处的“重定向”是修正页面入口的目标，不控制 GitHub 或第三方网站的 HTTP 重定向服务。

| 入口 | 目标 | 说明 |
| --- | --- | --- |
| 字幕版源码／软件首页 GitHub | [w0201a/Toki-Subtitle](https://github.com/w0201a/Toki-Subtitle) | 当前字幕版维护仓库 |
| 当前正式版 | [v2.1.66](https://github.com/w0201a/Toki-Subtitle/releases/tag/v2.1.66) | Root 与免 Root 共用通用包 |
| 免 Root 管理器 | [Toki LSPatch](https://github.com/w0201a/Toki-LSPatch/releases/latest) | 管理器单独提供，详见[加载诊断](NO_ROOT_DIAGNOSTIC_ZH.md) |
| 本版更新说明 | [2.1.66（186）](../RELEASE_NOTES_2.1.66.md) | 与 2.1.23 比较新增功能、历史修复和验证范围 |
| 下载校验 | [2.1.66 SHA-256](../SHA256SUMS-2.1.66.txt) | 核对下载的通用包 |
| 历史版本 | [旧校验文件与说明](releases/README.md) | 仅供核对对应版本 |
| 最新发行版下载 | [Releases latest](https://github.com/w0201a/Toki-Subtitle/releases/latest) | GitHub 自动跳转最新正式发行版 |
| 更新日志 | [CHANGELOG.md](../CHANGELOG.md) | 字幕版记录在前，上游历史在后 |
| 问题与修复 | [ISSUES_AND_FIXES.md](ISSUES_AND_FIXES.md) | 按验证证据区分已修复与待回归 |
| 字幕版问题反馈 | [Issue 模板](https://github.com/w0201a/Toki-Subtitle/issues/new/choose) | 避免把本字幕版问题发送给原作者 |
| 构建状态 | [GitHub Actions](https://github.com/w0201a/Toki-Subtitle/actions/workflows/build.yml) | 本仓库的构建状态 |
| 原作者／上游项目 | [MeiYongAI/Toki](https://github.com/MeiYongAI/Toki) | 保留原作者仓库入口与版权 |
| 原项目模块目录 | [Xposed-Modules-Repo/io.github.meiyongai.toki](https://github.com/Xposed-Modules-Repo/io.github.meiyongai.toki) | 上游目录，不是字幕版 2.x 的安装包 |
| 字幕版社区 | [Toki Subtitle Telegram 群组](https://t.me/Toki_Subtitle) | 字幕版交流与使用帮助 |
| 字幕版赞助 | 首页赞助选择器，[微信](../app/src/main/res/drawable-nodpi/sponsor_wechat_154er.jpg)／[支付宝](../app/src/main/res/drawable-nodpi/sponsor_alipay_154er.jpg) | 与原作者赞助分开说明 |

发行签名、安装迁移和发布步骤见 [RELEASING.md](../RELEASING.md)。

独立Toki的内置检查只查询此仓库的最新正式Release，首次打开一次、此后每月最多一次，每个新版本自动只提示一次；无更新不提醒，支持手动检查。
