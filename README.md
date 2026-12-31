# Toki Subtitle 2.1.80 (200)

**Rootless users need [Toki LSPatch](https://github.com/w0201a/Toki-LSPatch/releases/latest).** On rooted devices, enable Toki in LSPosed. Both setups use the same Universal APK.

[Download the stable release](https://github.com/w0201a/Toki-Subtitle/releases/tag/v2.1.80) · [Verify SHA-256](SHA256SUMS-2.1.80.txt) · [Changes since 2.1.66 and known issues](RELEASE_NOTES_2.1.80.md#english) · [中文说明](README.zh-CN.md)

Subtitles follow the current player as you open comments. Switch one comment back to its original text without affecting the others. Choose which controls to hide in Search, Inbox and the video feed. To prepare comments and captions for offline viewing in parallel, enable multithreaded downloads and translation under Downloads → Offline videos.

赞助完全自愿，不影响功能使用。可在首页打开「赞助字幕版开发」，选择微信或支付宝并保存原图扫码。收款码作为应用公开资源随源码发布。

[Recent changes](CHANGELOG.md) · [Feature verification (Chinese)](docs/FEATURE_STATUS_ZH.md) · [Issues and fixes](docs/ISSUES_AND_FIXES.md) · [Link destinations](docs/LINKS.md) · [Release guide](RELEASING.md)

Sponsorship is voluntary and does not gate features. The provided payment QR images are public application resources. Signing keys, device diagnostics, screenshots, host APKs and decompiled host files are excluded from this repository.

<img src="https://raw.githubusercontent.com/MeiYongAI/Toki/main/docs/assets/toki.svg" align="right" width="96" height="96" alt="Toki icon">

Toki Subtitle adds subtitle styling, comment translation, playback controls and page customization to TikTok.

[![Build](https://github.com/w0201a/Toki-Subtitle/actions/workflows/build.yml/badge.svg)](https://github.com/w0201a/Toki-Subtitle/actions/workflows/build.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)
[![Android 9+](https://img.shields.io/badge/Android-9%2B-3DDC84.svg)](#dependencies)

**English** · [简体中文](README.zh-CN.md)

[Download](https://github.com/w0201a/Toki-Subtitle/releases/latest) ·
[Subtitle repository](https://github.com/w0201a/Toki-Subtitle) ·
[Original author / upstream](https://github.com/MeiYongAI/Toki) ·
[Changelog](CHANGELOG.md) ·
[Report a problem](https://github.com/w0201a/Toki-Subtitle/issues/new/choose) ·
[Subtitle edition Telegram](https://t.me/Toki_Subtitle)

Toki provides feed filters, playback controls, media tools and region settings
through a Material 3 interface with 57 language options.

> **AI-generated project.** This module is developed with AI-generated code and
> may contain errors. Review changes and test carefully before relying on it.
>
> **Hide My Applist (HMA):** Do not hide Toki from TikTok. Toki does not provide
> HMA compatibility support. See [Troubleshooting](#troubleshooting).

## Table of contents

- [Install](#install)
- [Usage](#usage)
- [Features](#features)
- [Troubleshooting](#troubleshooting)
- [Development](#development)
- [Contributing](#contributing)
- [Support](#support)
- [Disclaimer](#disclaimer)
- [License](#license)

## Install

### Dependencies

| Requirement | Supported configuration |
| --- | --- |
| Android | Android 9 (API 28) or newer |
| Rootless | [Toki LSPatch](https://github.com/w0201a/Toki-LSPatch/releases/latest) configured with the target TikTok app and the external Toki module |
| Rooted | LSPosed with **libxposed API 102** support |
| TikTok | On a configured rootless device running **47.6.3**, the module loaded and read its settings after the upgrade from 192 to 200. |
| Module scope | `com.zhiliaoapp.musically` or `com.ss.android.ugc.trill` |

Adaptation targets the official TikTok client. Code can differ across distribution channels even for the same version. Other builds and third-party clients require separate testing.

### Enable the module

Export your settings first. Production and Debug builds use different signatures. If Android reports a mismatch, keep the original data and check the source of the installed APK.

1. Install `Toki-Subtitle-2.1.80-universal-release.apk` from the [stable release](https://github.com/w0201a/Toki-Subtitle/releases/tag/v2.1.80).
2. Choose the setup that matches your device.
   - **Rootless** — Check the target app and external module in Toki LSPatch. An existing external setup can use an in-place Toki update. A copy embedded in an older patched app stays at its previous version.
   - **Rooted** — Enable Toki in LSPosed and select the installed TikTok package in its scope.
3. Reopen TikTok, allow adaptation to finish and check the loaded version on Toki Home. If the previous version still appears, check the manager's target and module selection.

## Usage

Long-press the Home tab in TikTok for in-app settings. Long-press subtitles to open the subtitle editor.

Open Toki to configure features, change the interface language, view feature
status or import/export settings from Home.

For example, to filter ads, enable ad filtering in the feed settings, restart
TikTok and check the feature status in Toki after opening TikTok.

- **Restart when prompted.** Newly enabled features, region spoofing, playback
  speed and immersive layout changes can require a new TikTok session. When
  Toki indicates that a restart is needed, force-stop TikTok and open it again.
- **Check feature status.** The status page distinguishes your requested
  settings from those applied in the current session and reports adaptation
  failures. Installed filtering and clean-mode features receive configuration
  updates during the session.
- **Keep configuration backups.** Export settings before reinstalling or
  making substantial changes, and import them from Home when needed.

### Enable multithreaded downloads and translation

In the offline video section of **Downloads and offline**, select **Multithreaded downloads and translation** and confirm after reading the warning. The option starts off on new installs and upgrades from older versions. Importing settings leaves it off. It only affects features already enabled and preserves their individual network permissions.

**Before enabling**, consider peak bandwidth, mobile data, battery drain and heat. Playback may stutter. Service throttling and retries can slow down downloads. Use a stable Wi-Fi connection when possible. You can turn the switch off immediately and let current requests finish.

For supported manual offline downloads, Toki submits up to two groups of videos. TikTok controls the actual transfers. The standard comment engine can handle up to three original pages, four offline translations and two media items at a time. Offline captions and live comment translations each allow up to three concurrent tasks. With acceleration off, Toki processes one item per queue and uses the original video submission path.

## Features

| Area | Options |
| --- | --- |
| Subtitles and comments | Native and custom styling, directional drag locks, comment and reply translation, per-row original text and sticker saving. |
| Feed filters | Filter ads across video feeds, including creator profiles. On For You, filter LIVE, photos, AI-labeled videos/photos, topic/creator cards, keywords, authors, duration, views and likes; block offline video insertion. |
| Layout cleanup | Customize the top and bottom bars, Search, Inbox and video controls. Set opacity and fade timing for individual components. |
| Playback | Custom speeds, automatic clean mode, centered or fullscreen video, background audio unlock, progress-bar options and enhanced auto scroll across video pages. |
| Media and tools | Prefer watermark-free downloads, set custom save folders, handle audio restrictions, configure translation and copy original or translated comment text. |
| Region | Spoof SIM/region, language, time zone and location within TikTok; display creator regions. |
| Management | Feature status, settings import/export, automatic method discovery and 57 interface language options. |

## Troubleshooting

### How to apply method-discovery results

Check the loaded version and adaptation status on Toki Home, then switch videos. If discovery fails, check feature diagnostics and [report the problem](#contributing).

### TikTok crashes before the discovery dialog appears

If you use Hide My Applist (HMA), check whether it hides Toki
(`io.github.meiyongai.toki`) from TikTok. Logs from the previous implementation
confirmed a startup crash when the discovery dialog could not find the hidden
module package. The current source changes the resource-loading path, but the
affected devices and HMA configuration have not been verified with that change.

Remove Toki from the apps hidden from TikTok, or disable HMA's hiding rules for
TikTok, then force-stop TikTok and reopen it. **Toki does not provide HMA
compatibility support. Do not hide Toki from TikTok while using the module.**

If the crash persists, include your HMA version and the LSPosed and crash logs
from the same launch with your [bug report](#contributing).

### A setting has no effect

Check the external module in Toki LSPatch or the selected TikTok scope in LSPosed. Confirm the loaded version and feature switch. Follow restart instructions on the status page. Include your TikTok version, distribution channel and loading method in issue reports.

## Development

Run `:app:testDebugUnitTest` for a test-only pass. The [release guide](RELEASING.md) covers the isolated compatibility module, Universal build, signing and package checks.

[w0201a/Toki-Subtitle](https://github.com/w0201a/Toki-Subtitle) maintains this edition, its issues and releases, with contributions by 154Er and Gi-Ai154M. The original author is [MeiYongAI](https://github.com/MeiYongAI/Toki). The [upstream module catalog](https://github.com/Xposed-Modules-Repo/io.github.meiyongai.toki) distributes upstream builds, not this edition. See [RELEASING.md](RELEASING.md) for this edition’s release process.

### Environment

| Component | Version or requirement |
| --- | --- |
| IDE | Android Studio, or Android SDK command-line tools |
| Gradle runtime | JDK 21; Java source/target level is 17 |
| Android SDK | Platform 37 (`platforms;android-37.0`), Build Tools 37.0.0 |
| Build plugins | Android Gradle Plugin 9.4.0; Kotlin Compose plugin 2.2.10 |
| Gradle | 9.7.1, provided by the wrapper |
| App SDK levels | `compileSdk = 37`, `targetSdk = 35`, `minSdk = 28` |

Dependencies are resolved from Google Maven and Maven Central; Gradle plugins
also use the Gradle Plugin Portal. Set `JAVA_HOME` or Android Studio's Gradle
JDK to JDK 21, and configure the SDK through `ANDROID_HOME` or a local
`local.properties` file. Machine-specific paths stay outside version control.

### Build and test

Clone the repository and install the SDK packages used by CI:

```bash
git clone https://github.com/w0201a/Toki-Subtitle.git
cd Toki-Subtitle
sdkmanager "platforms;android-37.0" "build-tools;37.0.0"
```

Build a debug APK and run the same verification tasks as
[CI](.github/workflows/build.yml):

```bash
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleRelease
```

In Windows PowerShell, use:

```powershell
.\gradlew.bat :app:assembleDebug
.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleRelease
```

For release-specific lint checks, run `:app:lintRelease` with the wrapper.
Release builds enable R8 and resource shrinking.

| Build | APK output |
| --- | --- |
| Debug | `app/build/outputs/apk/debug/app-debug.apk` |
| Release without signing configuration | `app/build/outputs/apk/release/app-release-unsigned.apk` |
| Release with signing configuration | `app/build/outputs/apk/release/app-release.apk` |
| Universal for publication | `app/build/outputs/apk/universal/app-universal.apk` |

### Sign a release

Copy [signing.properties.example](signing.properties.example) to
`keystore/keystore.properties`, then supply your own keystore path, alias and
credentials. Keystore paths are relative to the repository root. Without this
file, the release APK is unsigned and must be signed before installation.

Keep your keystore and `keystore/keystore.properties` private and backed up.
Updates to the same installed app require the same signing key. The project's
published release certificate fingerprint is:

```text
SHA-256 21:ED:E4:0E:2C:F1:8C:30:C1:9C:B4:1F:89:C0:F6:18:3B:78:05:3E:56:74:26:50:E7:14:CD:E2:A7:26:25:3C
```

### Source layout and adaptation

| Path | Purpose |
| --- | --- |
| `app/src/main/java/io/github/meiyongai/toki/` | Module entry point, hooks, configuration and Compose UI |
| `app/src/main/res/` | Android resources and translations |
| `app/src/main/resources/META-INF/xposed/` | Xposed module entry, API requirements and scope |
| `app/src/main/resources/toki-host-rules.tsv` | Host-code fingerprint rules |
| `app/src/test/java/io/github/meiyongai/toki/` | Unit and resource/layout tests |

<details>
<summary>Feature installation and method-discovery behavior</summary>

Toki selects features from the startup configuration. When all main features
are off, it keeps session diagnostics without business hooks or adaptation
scanning. SIM, language, time zone, GPS, download-path changes, status bar and duration
alerts do not require symbol scanning; watermark-free downloads require source-selection
adaptation. Saved progress-bar sub-options and
region presets do not enable their parent features.

Official host builds use a common set of code fingerprints and member contracts.
There are no adaptation branches selected by version number or download source.
Unmatched code is reported as an adaptation failure.

</details>

## Contributing

Use [GitHub Issues](https://github.com/w0201a/Toki-Subtitle/issues/new/choose) for bug
reports and feature requests, or join the [Telegram group](https://t.me/Toki_Subtitle)
for questions and discussion.

For a bug report, include:

- Toki and TikTok versions, plus the TikTok download source.
- Android version, device model and Toki LSPatch or LSPosed version.
- Reproduction steps, relevant settings, and expected/actual behavior.
- Whether method discovery completed, feature status and relevant LSPosed logs.
  For crashes, include crash logs from the same launch.

Remove personal information before sharing logs or screenshots. Follow the
issue templates; do not upload TikTok APKs or decompiled host code.

Pull requests are welcome. Describe the problem, resulting behavior and how
you verified the change. Run unit tests and lint before submitting, update
both README translations when changing documented behavior, and keep generated
build files, local SDK paths and signing credentials out of commits.

## Support

If Toki is useful to you, you can support development through
[Ko-fi](https://ko-fi.com/meiyongai) or
[Alipay](https://github.com/MeiYongAI/Toki/blob/main/app/src/main/res/drawable-nodpi/alipay.jpg). These are
the original author MeiYongAI’s sponsorship channels, retained to support the upstream work.

For this subtitle edition by 154Er and Gi-Ai154M, use the home-screen sponsor selector: [WeChat Pay](app/src/main/res/drawable-nodpi/sponsor_wechat_154er.jpg) / [Alipay](app/src/main/res/drawable-nodpi/sponsor_alipay_154er.jpg). Sponsorship is optional and does not unlock features.

<details>
<summary>USDT · TRC20 / Tron</summary>

`TXoTeZLpbQdn4wZF51858bC3zCwS822HbB`

Use the TRC20 (Tron) network only. Verify the address and network before sending.

</details>

## Disclaimer

Toki is an independent project, not affiliated with or endorsed by TikTok or
ByteDance. It modifies app behavior and is provided **as is**, without warranties
of compatibility, reliability or account safety. Use it at your own risk and
follow applicable laws and platform terms. Respect creators' rights; download
or reuse content only with permission.

## License

Original author: Copyright © 2026 MeiYongAI. Subtitle edition contributions: © 2026 154Er and Gi-Ai154M. Licensed under the [MIT License](LICENSE).
Dependency credits and licenses are listed in
[Third-party notices](THIRD_PARTY_NOTICES.md).
