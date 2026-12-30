# Toki

## Toki Subtitle 2.1.66 (186) · Stable

**Rootless installations require [Toki LSPatch](https://github.com/w0201a/Toki-LSPatch/releases/latest).** Use LSPosed on rooted devices. Install the [Universal APK](https://github.com/w0201a/Toki-Subtitle/releases/download/v2.1.66/Toki-Subtitle-2.1.66-universal-release.apk), reopen TikTok, then check the loaded version in Toki. The manager is distributed separately.

[What changed since v2.1.23](RELEASE_NOTES_2.1.66.md) · [SHA-256](SHA256SUMS-2.1.66.txt) · [简体中文](README.zh-CN.md)

New features include per-control fading, entry discovery, player-relative subtitles, individual comment translation controls, optional parallel downloads and panorama export. An in-place upgrade was tested on a configured rootless device with TikTok 47.6.3. See the release notes for limitations and the [feature list](docs/FEATURE_STATUS_ZH.md) for details.

## Historical development · Toki 2.1.29 /149

Completed translations of comments and replies get a separate “Translated” badge. Copied and cached text stays unchanged. Subtitles stay within the visible player area, and status bar hiding follows the playing video across swipes. Device verification is pending.

This source snapshot is a local development candidate. It unifies native-caption and Toki subtitle ownership across renderer callbacks, playback-timeline fallback, video changes and delayed native frames. Subtitle dragging and long-press settings remain page-local. Unknown cleanup controls discovered after a TikTok update stay visible and are recorded for review instead of being guessed or hidden.

Long presses stay on the same player page across cue changes. Under Cleanup, enable entry discovery and refresh after visiting the relevant menus. This also checks recently loaded side menus that were empty at creation. The first group of profile menu IDs establishes a baseline. Playback, drag, long-press, restoration and live menu changes still need device verification. The existing Root requirement for the published release remains in force.

## Historical release 2.1.23 /143 — Root required

> **This version cannot be used without root. A rooted device with LSPosed is required. Rootless injection is still unavailable.** Companion activation alone is not proof of working features.

[Download](https://github.com/w0201a/Toki-Subtitle/releases/tag/v2.1.23) · [Release notes](RELEASE_NOTES_2.1.23.md) · [Changelog](CHANGELOG.md)

New: one update check on first opening, then at most monthly while the standalone app is opened; one automatic notice per newer stable version; manual checking; feature/bug-fix notes. Automatic no-update/failure results remain silent. No background host wakeups, APK downloads or automatic installation. The homepage includes the root-only warning and on-demand current release notes.

Includes caption observation recovery, indexed comment reading, acknowledged configuration publication and companion reconnection fixes. These do not restore rootless injection. The APK uses the existing production certificate and must not be installed by uninstalling a differently signed Debug build. Publication is explicitly authorized; tests, signatures and artifact verification are recorded separately from runtime feature acceptance.

Verification: 1441 local tests, zero failures (3 existing environment skips); 37 update-focused tests passed. Production signing continuity, both optimized runtimes, non-debuggable flags and alignment were checked. Full real-device feature acceptance remains separate.


Published November 8, 2026 at 16:08 JST. All three public asset downloads matched local SHA-256 values; the compiled updater parsed the published v2.1.23 metadata and notes.


## Historical development: Toki 2.1.22-debug /142

The current scope permits changes and updates to **Toki only**: no LSPatch/TikTok replacements, patched-host changes, extra test-app installations, network switching, or data resets. This candidate restores the companion service after Toki process recreation using the installed manager's existing pull endpoint, with bounded background retries and binding cleanup. Configuration acknowledgment and Binder connection are separate facts; saved settings remain unchanged.

The first 57 targeted tests and all 1,404 local tests passed (3 existing environment skips). The verified APK was installed as a Toki-only update; saved configuration and host/manager APK hashes were unchanged. Companion reconnection after process recreation was verified. However, a continuously captured host launch still failed in framework Kotlin bootstrap before module dispatch, and video remained unavailable. Actual module entry and individual feature behavior are not accepted. Activation UI has alternated while actual functionality remains unavailable; a green badge is not acceptance. The objective remains complete rootless feature usability and upgrade regression, not a framework or one-off host package. See the [current rootless investigation](docs/NO_ROOT_DIAGNOSTIC_ZH.md).

## Historical module work: 2.1.21-debug /141

This continuation changes **Toki only**, not TikTok or LSPatch. It fixes losing the selected native-caption observer after an empty EXPANDED frame and removes repeated full reply scans from comment adapter bindings. The old module failed the new caption reproduction; the corrected 12 targeted tests pass. Local/CI full runs have 1370 tests, zero failures, with three/four environment skips. The same-signer standalone Toki APK is built and verified; this does not prove the original playback scenario, actual translation throughput or the rootless device is fixed. Live140 data still reports failing host requests with network=-2223. Previous framework experiments are historical and are not this module's delivery.

## Historical framework experiment (not a release recommendation)

A reusable build-time Kotlin isolation fix now produces a source-built LSPatch manager and CLI, not a user-specific TikTok package. The 203-task build and 8 transform regressions passed. Two synthetic apps (old Kotlin / no Kotlin) entered their test module in both integrated and manager modes on Android13 physical hardware; the manager launched side-by-side. Four native7306 binaries were reused from the reviewed487 manager, not rebuilt. The Huawei API29 report environment, real Toki features, and production signing/safe migration remain unverified. See [reproducible framework integration](integrations/lspatch-kotlin-isolation/README.md). No original-manager uninstall, data reset, or automatic retargeting of existing patched apps is performed.

## Non-root delivery correction (2026-11-08)

**Toki is distributed to multiple users. A second patch of one user's already patched TikTok is not the product deliverable.** The local host cover-test APK is a diagnostic experiment only, not recommended for installation or redistribution and not evidence of general compatibility. Toki remains a standalone module APK. The observed Vector failure occurs before module entry and requires a reusable framework build/loader fix plus a clear signing/upgrade path and cross-device end-to-end validation. Users must not have to submit their individual TikTok APKs for manual modification. The general non-root solution is still incomplete; no automatic framework installation, uninstall or data clearing is authorized.

### Source/build continuation: 2.1.20 /140 (not publicly released)

Posted native-caption text observation, outside dismissal and indexed fair comment scheduling are built and locally/CI checked: 1365 tests, zero failures, three local/four cloud environment skips. The latest non-root report fails in Vector bootstrap before Toki. An isolated loader made from the supplied LSPatch487 reproduces and avoids the exact Intrinsics failure in a standalone Android13 ART test, but it is not an installable manager or a Huawei API29 end-to-end fix. The supplied patched TikTok47.4.16 was subsequently confirmed to use Manager mode. A local same-package/version/certificate cover-test APK now passes independent APK signature and alignment checks while preserving the original manager configuration and application data bytes; it has not been installed or verified on the reported Huawei API29 phone. No data was cleared, no framework installed and no new public release created. See [rootless evidence and boundaries](docs/NO_ROOT_DIAGNOSTIC_ZH.md).

## Toki Subtitle edition

**Source continuation: 2.1.19 /139 (not a published release).** Unset comment quotas now share 200 roots /1000 replies /15 replies per thread, while explicit settings and stored rows remain intact. Migration provenance is retained across device-scope copies and restarts so damaged legacy pages cannot silently become ready; 49 targeted regressions passed without skips. Build138 and build139 have now passed local tests/lint/unified package verification. Build139 has 1360 tests with zero failures (three local/four cloud environment-specific skips), and CI run 42376745007 passed. This does not install, load or publicly release build139. No phone is currently connected, and Huawei non-root / full subtitle playback scenarios remain unverified. See the [source and artifact status](docs/SOURCE_STATUS.md) for the exact boundary.

### Test prerelease: 2.1.17-debug /137

The source and changelog now include the previously local 2.1.2–2.1.16 repair sequence. Patch numbers carry at 100; intermediate 127–135 APKs were incorrectly labeled 2.2.x and are documented, not silently renamed. See [current evidence and limitations](docs/FEATURE_STATUS_ZH.md), [continuous changelog](CHANGELOG.md), and [non-root report findings](docs/NO_ROOT_DIAGNOSTIC_ZH.md).

This snapshot includes a durable comment repository, independent root/reply quotas, up to four different videos translating concurrently, a single page-local subtitle presenter, and fail-closed non-root startup/Binder ownership repairs. The 195 targeted regressions passed, including API29 failure replay. **The reported Huawei/LSPatch/47.4.16 environment has not been retested end to end**; the connected Android13/47.6.3 phone is a different environment. The corrected outer APK and embedded payload passed version, CRC, signature, alignment, entry-point and provider checks. Build136 remains a GitHub draft. Build137 passed local and cloud tests/lint/unified packaging: 1344 tests, zero failures, with three local and four cloud environment-specific skips. [Download the verified test prerelease](https://github.com/w0201a/Toki-Subtitle/releases/tag/v2.1.17-debug). No device is currently connected, and it is not declared stable. The historical stable release remains separate.


[当前功能状态与验证范围](docs/FEATURE_STATUS_ZH.md) · [更新记录](CHANGELOG.md)

An MIT-licensed derivative of [MeiYongAI/Toki](https://github.com/MeiYongAI/Toki). Upstream attribution and community links are retained below; download and issue links target this edition.

This edition adds subtitle drag controls and independent axis locks, subtitle display during clean-screen playback, translation scheduling and feed prefetch improvements, comment poll translation, long-description translation with final-layout rendering, and a home-screen sponsor selector with original WeChat Pay / Alipay images.

Build Debug by default: `./gradlew :app:assembleDebug` (Windows: `gradlew.bat`). Requires Android SDK 37, Build Tools 37.0.0 and JDK 21 or later. Enable the module for TikTok in LSPosed, or use a compatible non-Root injection setup. Internal host interfaces are version-dependent; current device checks include TikTok 47.4.16. Signed public releases use the unified build described in [RELEASING.md](RELEASING.md).

Starting with 2.0.16 Debug, subtitle extensions automatically invalidate their cache after a host code update and discover structural matches in the background. Discovery saves and applies verified hooks in the running process; switch videos to refresh existing content. No computer connection is needed, and later launches reuse the cache. Obfuscated names may change while code structure stays compatible. Missing or ambiguous extensions are disabled independently and reported in feature status. Relationship contracts cover poll bridge binding, subtitle frame-to-renderer calls and description video-field writes; individual members remain independently verified even when unrelated methods change. Major implementation changes can still require maintained rules; future-version compatibility is not guaranteed. CI builds Debug by default; unsigned Release requires an explicit manual selection.

[Recent changes](CHANGELOG.md) · [Issues and fixes](docs/ISSUES_AND_FIXES.md) · [Link destinations](docs/LINKS.md) · [Release guide](RELEASING.md)

Sponsorship is voluntary and does not gate features. The provided payment QR images are public application resources. Signing keys, device diagnostics, screenshots, host APKs and decompiled host files are excluded from this repository.

<img src="https://raw.githubusercontent.com/MeiYongAI/Toki/main/docs/assets/toki.svg" align="right" width="96" height="96" alt="Toki icon">

An LSPosed module that gives you more control over your TikTok experience.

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
| Root | **Required for this release; rootless use is unavailable** |
| Framework | A working LSPosed installation supporting **libxposed API 102** |
| TikTok | Official client; on-device adaptation uses code identity. TikTok **47.4.16** was exercised on a Huawei device; compatibility of every feature and future version is not guaranteed. |
| Module scope | `com.zhiliaoapp.musically` or `com.ss.android.ugc.trill` |

Toki supports **official TikTok clients only**. Third-party modified clients,
including TikTok Central, are not supported or adapted.

Toki requires the framework to apply changes to TikTok. Other TikTok versions
are outside the documented compatibility scope. Download
variants can contain different code, so a listed version alone does not
guarantee that every feature will work.

### Enable the module

**2.1.23 requires Root. Do not follow rootless/LSPatch installation experiments for this release. A differently signed Debug build cannot be covered by the production APK; do not uninstall or clear its data to force installation.**

1. Download and install the Toki APK from
   [Releases](https://github.com/w0201a/Toki-Subtitle/releases/latest).
2. Enable Toki in LSPosed and select your installed TikTok in the module scope.
3. Open Toki, check the activation status on Home and choose the features you
   want to enable.
4. Force-stop TikTok and open it again. If a method-discovery dialog appears,
   let it finish and dismiss the completion message. In 2.0.16 Debug, verified
   features apply automatically; switch videos to refresh existing content.

Verified builds use bundled adaptation results without first-run discovery. Other builds
run native method discovery. In 2.0.16 Debug, results apply automatically after verification.

## Usage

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
| Feed filters | Filter ads across video feeds, including creator profiles. On For You, filter LIVE, photos, AI-labeled videos/photos, topic/creator cards, keywords, authors, duration, views and likes; block offline video insertion. |
| Layout cleanup | Separate top navigation, bottom navigation and video-page controls, including rewards, activity cards and the stop auto-scroll button, plus opacity settings. |
| Playback | Custom speeds, automatic clean mode, centered or fullscreen video, background audio unlock, progress-bar options and enhanced auto scroll across video pages. |
| Media and tools | Prefer watermark-free downloads, set custom save folders, handle audio restrictions, configure translation and copy original or translated comment text. |
| Region | Spoof SIM/region, language, time zone and location within TikTok; display creator regions. |
| Management | Feature status, settings import/export, automatic method discovery and 57 interface language options. |

## Troubleshooting

### How to apply method-discovery results

In 2.0.16 Debug, discovery applies verified features automatically. Dismiss the completion
message and switch videos to refresh existing content. If discovery fails, check Toki's
feature diagnostics and [report the problem](#contributing).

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

Check that Toki is enabled, the correct TikTok package is selected in LSPosed
and the relevant feature is enabled in Toki. Follow any restart instruction on
the feature status page. If adaptation fails, include the TikTok version and
download source in your report.

## Development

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
- Android version, device model and LSPosed version.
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

### Unified APK (2.0.36)

Use the same signed APK for modern Root frameworks and LSPatch local or integrated mode. In integrated mode, updating the standalone module does not update the copy already embedded in TikTok. Long-press the TikTok Home navigation button for in-app settings; long-press subtitles for the subtitle editor.

Build a unified test package with `scripts/build-universal.ps1 -ApiAar <api-102.0.0.aar>`. For official signing add `-PtokiProduction=true` with private signing properties configured. This disables debugging in both the outer package and embedded runtime. The package validator checks both entry points, API namespace isolation and identical discovery profiles. Signing files and device diagnostics must not be committed.
