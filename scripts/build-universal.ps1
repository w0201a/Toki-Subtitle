param([string]$ApiAar)
$workers = if ($env:TOKI_BUILD_WORKERS -match '^[1-9][0-9]?$') { [Math]::Min(2, [int]$env:TOKI_BUILD_WORKERS) } else { 2 }
$ErrorActionPreference = 'Stop'
Set-Location (Split-Path -Parent $PSScriptRoot)
$pair = "-PtokiBuildId=$([Guid]::NewGuid().ToString('N'))"
& ./scripts/build-lspatch.ps1 -ApiAar $ApiAar $pair @args
$payloadDir = './app/build/universal-assets/toki'
New-Item -ItemType Directory -Force -Path $payloadDir | Out-Null
Copy-Item -LiteralPath './app/build/outputs/apk/lspatch/app-lspatch.apk' -Destination "$payloadDir/legacy-payload.apk"
& ./gradlew.bat :app:assembleUniversal --no-daemon "--max-workers=$workers" $pair @args
if ($LASTEXITCODE -ne 0) { throw 'Unified build failed' }
python -X utf8 scripts/verify-universal.py app/build/outputs/apk/universal/app-universal.apk --expected-payload app/build/outputs/apk/lspatch/app-lspatch.apk
if ($LASTEXITCODE -ne 0) { throw 'Unified package verification failed' }
