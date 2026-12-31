# Toki Subtitle releases

## Public artifact boundary

Ship one verified Toki Universal APK. The `lspatch` build type produces the internal Toki module for the legacy API. Keep that intermediate APK, framework experiments, managers, patchers and third-party apps out of user downloads. The build compares the embedded module with its input. Run `python -B scripts/test_verify_universal.py` for the packaging regression tests.

The [earlier local-mode experiment](docs/NO_ROOT_DIAGNOSTIC_ZH.md) used a custom loader. The current rootless upgrade test covers one device configured with Toki LSPatch. Verify other frameworks separately.

Original Toki author: MeiYongAI. Subtitle edition contributors: 154Er and Gi-Ai154M.

Public releases use one signed Universal APK containing the modern entry and the isolated compatibility runtime. Both layers use the release certificate, R8 and resource shrinking with debugging disabled. For [2.1.80 (200)](https://github.com/w0201a/Toki-Subtitle/releases/tag/v2.1.80), rootless users need [Toki LSPatch](https://github.com/w0201a/Toki-LSPatch/releases/latest). Root users can use LSPosed. The Root requirement documented for 2.1.23 applies to that older release.

## Verify the published download

Download the APK and checksum from the same release. On Windows, run the following in their download directory and compare the full hash against the line for the APK.

```powershell
Get-FileHash -Algorithm SHA256 -LiteralPath .\Toki-Subtitle-2.1.80-universal-release.apk
Get-Content -LiteralPath .\SHA256SUMS-2.1.80.txt
```

## Build a Universal package

On Windows, with the local signing configuration available, run:

```powershell
$api = Get-ChildItem "$env:USERPROFILE/.gradle/caches/modules-2/files-2.1/io.github.libxposed/api/102.0.0" -Recurse -Filter '*.aar' | Select-Object -First 1 -ExpandProperty FullName
./scripts/build-universal.ps1 -ApiAar $api '-PtokiProduction=true'
```

The script builds and checks the isolated runtime, embeds it, and checks the unified APK at `app/build/outputs/apk/universal/app-universal.apk`. `:app:assembleRelease` remains available for a modern-entry-only build; it is not the unified public artifact.

Published release APKs are signed locally with the dedicated subtitle edition release certificate. The private keystore and `keystore/keystore.properties` are excluded from Git and never uploaded. Keep a private backup of both files to sign future updates with the same certificate.

GitHub Actions runs unit tests and lint, builds Debug and a unified test APK, and can optionally build unsigned Release. No production signing credentials are provided to Actions. Install the signed unified APK from GitHub Releases instead. Releases include a SHA-256 checksum file and Chinese / English notes describing the final behavior and actual validation scope.

The dedicated release certificate differs from the development Debug certificate. Android cannot install one over the other with the same package ID. Back up settings before any user-managed migration; publishing a release does not uninstall or clear the existing app.

Before publishing, verify the APK signature using Android SDK `apksigner verify --verbose --print-certs` and scan the complete Git history using `gitleaks git --redact --config .gitleaks.toml`.

Update `app/build.gradle.kts`, `CHANGELOG.md`, both READMEs and the curated issue record before committing. Stage only application sources, their tests, public documentation and necessary build files. Local device captures, raw diagnostics, host APKs, decompiled files, temporary scripts and private signing material remain local. Create the version tag on the pushed commit, attach the Universal APK, SHA-256 file and release notes to a draft release, then publish after checking the remote assets.

## Incremental release records

Every small change receives its own dated version entry in CHANGELOG.md, including Debug-only iterations. A production release adds a new summary entry; it never replaces prior entries. Update both READMEs and docs/ISSUES_AND_FIXES.md with the release status, verification scope and signature guidance. The current subtitle-edition source and release destination is w0201a/Toki-Subtitle; upstream links are attribution, not upload destinations.

Keep current release notes and checksums at the repository root. Move superseded files to [the release archive](docs/releases/README.md) and update relative links. Review the full file list, including renames, before pushing. Preserve published tags and release assets.

## In-app update policy (2.1.23 onward)

- Publish stable versions with numeric `vMAJOR.MINOR.PATCH` tags, for example `v2.1.23`. Drafts and prereleases are not automatic update candidates.
- Keep new-feature and bug-fix notes in the release body. This is the plain-text content the app shows before a user explicitly opens the release page; do not rely on an external changelog alone.
- Document the supported manager and update path first. Report rooted and rootless test coverage separately. Include known issues and a comparison with the preceding stable release.
- Opening Toki or a TikTok instance with Toki loaded checks for stable releases. Dismissing a notice allows it to appear again. Skipping a version suppresses notices for that version only. A manual check is available on the home screen. Downloads and installation require user action.
- Verify the remote uploaded APK/checksum/notes against local SHA-256 values while the release is still a draft. Publish the stable release and set it latest only after that verification. Never upload private signing material, host APKs, device logs, or debug fixture apps.
