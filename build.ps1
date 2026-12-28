param(
    [string]$SdkRoot = "",
    [string]$Keystore = "$env:USERPROFILE\.android\debug.keystore",
    [string]$KsPass = "pass:android",
    [string]$KeyPass = "pass:android",
    [string]$KeyAlias = ""
)

$ErrorActionPreference = "Stop"

# 1. Resolve Android SDK root
if (-not $SdkRoot) {
    $SdkRoot = @(
        $env:ANDROID_HOME,
        $env:ANDROID_SDK_ROOT,
        "$env:LOCALAPPDATA\Android\Sdk",
        "D:\Android\Sdk"
    ) | Where-Object { $_ -and (Test-Path (Join-Path $_ "build-tools")) } | Select-Object -First 1

    if (-not $SdkRoot) {
        throw "Android SDK not found. Set ANDROID_HOME or pass -SdkRoot."
    }
}

# 2. Pick latest installed build-tools containing aapt2
$BuildToolsDir = Get-ChildItem "$SdkRoot\build-tools" -Directory -ErrorAction Stop |
    Where-Object { Test-Path (Join-Path $_.FullName "aapt2.exe") } |
    Sort-Object {
        $v = $_.Name -replace '[^0-9\.].*$', ''
        try { [version]$v } catch { [version]"0.0.0" }
    } -Descending |
    Select-Object -First 1

if (-not $BuildToolsDir) {
    throw "No build-tools with aapt2.exe found in $SdkRoot\build-tools"
}
$BuildTools = $BuildToolsDir.FullName

# 3. Pick latest installed Android platform >= 35 (or highest available)
$PlatformDir = Get-ChildItem "$SdkRoot\platforms" -Directory -ErrorAction Stop |
    Where-Object { $_.Name -match '^android-(\d+)$' -and (Test-Path (Join-Path $_.FullName "android.jar")) } |
    Sort-Object { [int]($_.Name -replace '^android-', '') } -Descending |
    Select-Object -First 1

if (-not $PlatformDir) {
    throw "No Android platform jar found in $SdkRoot\platforms"
}
$PlatformJar = Join-Path $PlatformDir.FullName "android.jar"
$TargetApi = [int]($PlatformDir.Name -replace '^android-', '')

# 4. Auto-create debug keystore if default path is missing
$DefaultDebugKs = "$env:USERPROFILE\.android\debug.keystore"
if (-not (Test-Path $Keystore)) {
    if ($Keystore -eq $DefaultDebugKs) {
        $ksDir = Split-Path $Keystore -Parent
        if (-not (Test-Path $ksDir)) { New-Item -ItemType Directory -Force $ksDir | Out-Null }
        Write-Host "[0/5] Generating debug.keystore..."
        & keytool -genkeypair -v `
            -keystore $Keystore `
            -storepass android `
            -alias androiddebugkey `
            -keypass android `
            -keyalg RSA -keysize 2048 -validity 10000 `
            -dname "CN=Android Debug,O=Android,C=US"
        if ($LASTEXITCODE -ne 0) { exit 1 }
    } else {
        throw "Keystore not found: $Keystore"
    }
}

$Root = $PSScriptRoot
$Build = Join-Path $Root "build"
$OutDir = Join-Path $Root "out"

if (Test-Path $Build) { Remove-Item -Recurse -Force $Build }
New-Item -ItemType Directory -Force "$Build\gen", "$Build\classes", "$Build\dex", $OutDir | Out-Null

Write-Host "SDK: $SdkRoot | BuildTools: $($BuildToolsDir.Name) | Platform: $($PlatformDir.Name)"

Write-Host "[1/5] Compiling, linking, and optimizing resources with aapt2..."
& "$BuildTools\aapt2.exe" compile --dir "$Root\res" -o "$Build\res.zip"
if ($LASTEXITCODE -ne 0) { exit 1 }

& "$BuildTools\aapt2.exe" link `
    -o "$Build\linked.apk" `
    -I $PlatformJar `
    --manifest "$Root\AndroidManifest.xml" `
    --java "$Build\gen" `
    --proguard "$Build\aapt_rules.pro" `
    --min-sdk-version 21 `
    --target-sdk-version ([Math]::Min($TargetApi, 35)) `
    "$Build\res.zip"
if ($LASTEXITCODE -ne 0) { exit 1 }

& "$BuildTools\aapt2.exe" optimize `
    --collapse-resource-names `
    --shorten-resource-paths `
    -o "$Build\unsigned.apk" `
    "$Build\linked.apk"
if ($LASTEXITCODE -ne 0) { exit 1 }

Write-Host "[2/5] Compiling Java sources (release, stripped debug tables)..."
$JavaFiles = @(
    Get-ChildItem -Recurse "$Build\gen" -Filter *.java | ForEach-Object { $_.FullName }
    Get-ChildItem -Recurse "$Root\src" -Filter *.java | ForEach-Object { $_.FullName }
)

& javac --release 8 -g:none -encoding UTF-8 -cp $PlatformJar -d "$Build\classes" $JavaFiles
if ($LASTEXITCODE -ne 0) { exit 1 }

Write-Host "[3/5] Shrinking and optimizing bytecode to DEX with R8..."
$Classes = @(Get-ChildItem -Recurse "$Build\classes" -Filter *.class | ForEach-Object { $_.FullName })
$D8Jar = Join-Path $BuildTools "lib\d8.jar"
$PgRules = Join-Path $Root "proguard-rules.pro"
if ((Test-Path $D8Jar) -and (Test-Path $PgRules)) {
    & java -cp $D8Jar com.android.tools.r8.R8 `
        --release `
        --min-api 21 `
        --lib $PlatformJar `
        --pg-conf "$Build\aapt_rules.pro" `
        --pg-conf $PgRules `
        --output "$Build\dex" `
        $Classes
} else {
    & "$BuildTools\d8.bat" --release --min-api 21 --lib $PlatformJar --output "$Build\dex" $Classes
}
if ($LASTEXITCODE -ne 0) { exit 1 }

Write-Host "[4/5] Packing uncompressed (STORED) classes.dex and aligning APK..."
Copy-Item "$Build\unsigned.apk" "$Build\withdex.apk" -Force
# Use JDK jar (method 0 STORED, no manifest) so ART mmaps classes.dex directly from base.apk without copying into base.vdex
& jar ufM0 "$Build\withdex.apk" -C "$Build\dex" classes.dex
if ($LASTEXITCODE -ne 0) { exit 1 }

& "$BuildTools\zipalign.exe" -f -p 4 "$Build\withdex.apk" "$Build\aligned.apk"
if ($LASTEXITCODE -ne 0) { exit 1 }

Write-Host "[5/5] Signing tenaya-remote.apk..."
$OutApk = Join-Path $OutDir "tenaya-remote.apk"
$signArgs = @(
    "sign",
    "--ks", $Keystore,
    "--ks-pass", $KsPass,
    "--key-pass", $KeyPass,
    "--v4-signing-enabled", "false",
    "--out", $OutApk
)
if ($KeyAlias) {
    $signArgs += @("--ks-key-alias", $KeyAlias)
}
$signArgs += "$Build\aligned.apk"

& "$BuildTools\apksigner.bat" @signArgs
if ($LASTEXITCODE -ne 0) { exit 1 }

Get-Item $OutApk | Select-Object FullName, Length, LastWriteTime