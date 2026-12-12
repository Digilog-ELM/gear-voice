#Requires -Version 5.1
Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem

$Root = Split-Path -Parent $PSScriptRoot
$Version = "0.4.0"
$ModId = "gear-voice"
$ModDisplayName = "GearVoice"

# Cross-check version consistency across mod.json and AndroidManifest.xml
$ModJsonObj = Get-Content (Join-Path $Root "mod\mod.json") -Raw -Encoding UTF8 | ConvertFrom-Json
if ($ModJsonObj.version -ne $Version) {
    throw "Version mismatch: mod/mod.json version '$($ModJsonObj.version)' != '$Version'"
}
$ManifestRaw = [System.IO.File]::ReadAllText((Join-Path $Root "app\AndroidManifest.xml"), [System.Text.Encoding]::UTF8)
if ($ManifestRaw -notmatch 'android:versionName="([^"]+)"' -or $Matches[1] -ne $Version) {
    throw "Version mismatch: app/AndroidManifest.xml versionName != '$Version'"
}
if ($ManifestRaw -notmatch 'android:versionCode="(\d+)"') {
    throw "Missing android:versionCode in app/AndroidManifest.xml"
}

function Resolve-ExistingPath([string[]]$Candidates, [string]$Label) {
    foreach ($c in $Candidates) {
        if ($c -and (Test-Path $c)) {
            return (Resolve-Path $c).Path
        }
    }
    throw "Could not locate $Label. Checked:`n  - $($Candidates -join "`n  - ")"
}

$NemesisRoot = Split-Path -Parent (Split-Path -Parent $Root)
$LauncherToolsCandidates = @(
    (Join-Path $NemesisRoot "build\Gen5WLauncher\.build-tools"),
    (Join-Path $NemesisRoot "launcher\build\Gen5WLauncher\.build-tools")
)
$LauncherTools = Resolve-ExistingPath $LauncherToolsCandidates "Gen5WLauncher .build-tools"

$JdkBin = Resolve-ExistingPath @(
    $(if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME "bin" } else { $null }),
    (Join-Path $LauncherTools "jdk\jdk-11.0.21+9\bin")
) "JDK bin directory"

$Jar = Join-Path $JdkBin "jar.exe"
$Javac = Join-Path $JdkBin "javac.exe"
$Java = Join-Path $JdkBin "java.exe"
$Keytool = Join-Path $JdkBin "keytool.exe"

$AndroidJar = Resolve-ExistingPath @(
    $(if ($env:ANDROID_HOME) { Join-Path $env:ANDROID_HOME "platforms\android-28\android.jar" } else { $null }),
    (Join-Path $LauncherTools "android-sdk\platforms\android-28\android.jar")
) "android-28 android.jar"

$Bt = Resolve-ExistingPath @(
    $(if ($env:ANDROID_HOME) { Join-Path $env:ANDROID_HOME "build-tools\28.0.3" } else { $null }),
    (Join-Path $LauncherTools "android-sdk\build-tools\28.0.3")
) "Android build-tools 28.0.3"

$Aapt = Join-Path $Bt "aapt.exe"
$D8Jar = Join-Path $Bt "lib\d8.jar"
$ZipAlign = Join-Path $Bt "zipalign.exe"
$ApkSignerJar = Join-Path $Bt "lib\apksigner.jar"

$HmgApiRef = Resolve-ExistingPath @(
    $env:HMGAPI_REPO,
    (Join-Path $NemesisRoot "build\HMG-API"),
    (Join-Path $NemesisRoot "launcher\build\HMG-API")
) "HMG-API repository"

$BuildDir = Join-Path $Root "build"
$DistDir = Join-Path $Root "dist"
$KeysDir = Join-Path $Root "keys"

if (Test-Path $BuildDir) { Remove-Item -Recurse -Force $BuildDir }
New-Item -ItemType Directory -Force -Path $BuildDir, $DistDir, $KeysDir | Out-Null

function Invoke-Checked([string]$Exe, [string[]]$ArgList, [string]$StepName) {
    Write-Host "[$StepName]" -ForegroundColor Cyan
    & $Exe @ArgList
    if ($LASTEXITCODE -ne 0) {
        throw "$StepName failed with exit code $LASTEXITCODE"
    }
}

function Write-Utf8Lf([string]$Path, [string]$Content) {
    $parent = Split-Path -Parent $Path
    if ($parent -and !(Test-Path $parent)) { New-Item -ItemType Directory -Force -Path $parent | Out-Null }
    $normalized = $Content -replace "`r`n", "`n" -replace "`r", "`n"
    $utf8NoBom = New-Object System.Text.UTF8Encoding($false)
    [System.IO.File]::WriteAllText($Path, $normalized, $utf8NoBom)
}

function Copy-FileNormalizedLf([string]$Src, [string]$Dst) {
    $text = [System.IO.File]::ReadAllText($Src, [System.Text.Encoding]::UTF8)
    Write-Utf8Lf $Dst $text
}

function Create-ForwardSlashZip([string]$SourceDir, [string]$OutZip) {
    if (Test-Path $OutZip) { Remove-Item -Force $OutZip }
    $srcFull = (Resolve-Path $SourceDir).Path.TrimEnd('\', '/')
    $fs = [System.IO.File]::Open($OutZip, [System.IO.FileMode]::Create)
    $zip = New-Object System.IO.Compression.ZipArchive($fs, [System.IO.Compression.ZipArchiveMode]::Create)
    try {
        $files = Get-ChildItem -Path $srcFull -Recurse -File | Sort-Object FullName
        foreach ($f in $files) {
            $rel = $f.FullName.Substring($srcFull.Length + 1).Replace('\', '/')
            $entry = $zip.CreateEntry($rel, [System.IO.Compression.CompressionLevel]::Optimal)
            $entryStream = $entry.Open()
            $inStream = [System.IO.File]::OpenRead($f.FullName)
            try { $inStream.CopyTo($entryStream) } finally { $inStream.Dispose(); $entryStream.Dispose() }
        }
    } finally {
        $zip.Dispose()
        $fs.Dispose()
    }
}

# 1. Compile HMG-API client SDK + HMG-API Engine tools
$ClientClasses = Join-Path $BuildDir "hmgapi-client"
$EngineClasses = Join-Path $BuildDir "hmgapi-engine"
New-Item -ItemType Directory -Force -Path $ClientClasses, $EngineClasses | Out-Null

$HmgClientSrc = Join-Path $HmgApiRef "core\client\java\hmgapi\client\HmgApi.java"
Invoke-Checked $Javac (@(
    "--release", "8", "-encoding", "UTF-8", "-Xlint:-options", "-nowarn",
    "-cp", $AndroidJar,
    "-d", $ClientClasses,
    $HmgClientSrc
)) "Compile HmgApi client"

$EngineSrcFiles = Get-ChildItem (Join-Path $HmgApiRef "core\runtime\java\hmgapi\engine") -Filter "*.java" | Select-Object -ExpandProperty FullName
Invoke-Checked $Javac (@(
    "--release", "8", "-encoding", "UTF-8", "-Xlint:-options", "-nowarn",
    "-cp", $AndroidJar,
    "-d", $EngineClasses
) + $EngineSrcFiles) "Compile HMG-API Engine tools"

# 2. Dedicated signing keys
$AppKeystore = Join-Path $KeysDir "gear-voice-app.p12"
if (!(Test-Path $AppKeystore)) {
    Invoke-Checked $Keytool @(
        "-genkeypair",
        "-keystore", $AppKeystore,
        "-storetype", "PKCS12",
        "-storepass", "gearvoicekey",
        "-keypass", "gearvoicekey",
        "-alias", "gearvoice",
        "-keyalg", "RSA",
        "-keysize", "2048",
        "-validity", "10000",
        "-dname", "CN=Gen5W GearVoice"
    ) "Generate dedicated APK keystore"
}

$SharedAuthorKey = Join-Path $NemesisRoot "_keys\digilog-elm-author.key"
$AuthorKey = if (Test-Path $SharedAuthorKey) { $SharedAuthorKey } else { Join-Path $KeysDir "gear-voice-author.key" }
if (!(Test-Path $AuthorKey)) {
    Invoke-Checked $Java @(
        "-cp", $EngineClasses,
        "hmgapi.engine.Signing",
        "keygen", $AuthorKey
    ) "Generate dedicated HMG-API ECDSA author key"
}

# 3. Stage mod folder
$ModStage = Join-Path $BuildDir "mod-stage"
$ModAppDir = Join-Path $ModStage "app"
$ModSvcDir = Join-Path $ModStage "svc"
New-Item -ItemType Directory -Force -Path $ModAppDir, $ModSvcDir | Out-Null

# 4. Build root Dalvik service JAR (svc/gear-voice-svc.jar)
$SvcClasses = Join-Path $BuildDir "svc-classes"
New-Item -ItemType Directory -Force -Path $SvcClasses | Out-Null
$SvcSrcFiles = Get-ChildItem (Join-Path $Root "svc\java") -Recurse -Filter "*.java" | Select-Object -ExpandProperty FullName
Invoke-Checked $Javac (@(
    "--release", "8", "-encoding", "UTF-8", "-Xlint:-options", "-nowarn",
    "-cp", "$AndroidJar;$ClientClasses",
    "-d", $SvcClasses
) + $SvcSrcFiles) "Compile GearVoiceDaemon root service"

$SvcInputJar = Join-Path $BuildDir "svc-input.jar"
Invoke-Checked $Jar @("cf", $SvcInputJar, "-C", $SvcClasses, ".", "-C", $ClientClasses, ".") "Bundle service classes"
$OutSvcJar = Join-Path $ModSvcDir "gear-voice-svc.jar"
Invoke-Checked $Java @(
    "-Xmx1024M", "-jar", $D8Jar,
    "--release", "--min-api", "19",
    "--lib", $AndroidJar,
    "--output", $OutSvcJar,
    $SvcInputJar
) "Dex GearVoiceDaemon -> svc/gear-voice-svc.jar"

# Verify all 8 packs x 4 gears (32 normalized PCM clips)
foreach ($p in @("pack1", "pack2", "pack3", "pack4", "pack5", "pack6", "pack7", "pack8")) {
    foreach ($g in @("p", "r", "n", "d")) {
        $clip = Join-Path $Root "app\assets\voice\$p\$g.pcm"
        if (!(Test-Path $clip) -or (Get-Item $clip).Length -lt 2000) {
            throw "Missing voice clip app\assets\voice\$p\$g.pcm (run tools\make_clips.py first)"
        }
    }
}

# 5. Build Mq4GearVoice APK (app/Mq4GearVoice.apk)
$AppWork = Join-Path $BuildDir "app"
$AppGen = Join-Path $AppWork "gen"
$AppClasses = Join-Path $AppWork "classes"
$AppDex = Join-Path $AppWork "dex"
New-Item -ItemType Directory -Force -Path $AppGen, $AppClasses, $AppDex | Out-Null

$BaseApk = Join-Path $AppWork "base.apk"
Invoke-Checked $Aapt @(
    "package", "-f", "-m",
    "-J", $AppGen,
    "-S", (Join-Path $Root "app\res"),
    "-A", (Join-Path $Root "app\assets"),
    "-M", (Join-Path $Root "app\AndroidManifest.xml"),
    "-I", $AndroidJar,
    "-F", $BaseApk
) "Package resources & manifest with aapt"

$AppJavaFiles = @(Get-ChildItem (Join-Path $Root "app\java") -Recurse -Filter "*.java" | Select-Object -ExpandProperty FullName) +
                @(Get-ChildItem $AppGen -Recurse -Filter "*.java" | Select-Object -ExpandProperty FullName)
Invoke-Checked $Javac (@(
    "--release", "8", "-encoding", "UTF-8", "-Xlint:-options", "-nowarn",
    "-cp", "$AndroidJar;$ClientClasses",
    "-d", $AppClasses
) + $AppJavaFiles) "Compile Mq4GearVoice APK Java"

$AppInputJar = Join-Path $AppWork "app-input.jar"
Invoke-Checked $Jar @("cf", $AppInputJar, "-C", $AppClasses, ".", "-C", $ClientClasses, ".") "Bundle APK classes"
Invoke-Checked $Java @(
    "-Xmx1024M", "-jar", $D8Jar,
    "--release", "--min-api", "19",
    "--lib", $AndroidJar,
    "--output", $AppDex,
    $AppInputJar
) "Dex Mq4GearVoice APK -> classes.dex"

$UnsignedApk = Join-Path $AppWork "unsigned.apk"
$AlignedApk = Join-Path $AppWork "aligned.apk"
Copy-Item $BaseApk $UnsignedApk -Force
$apkZip = [System.IO.Compression.ZipFile]::Open($UnsignedApk, [System.IO.Compression.ZipArchiveMode]::Update)
try {
    $dexFile = Join-Path $AppDex "classes.dex"
    $dexEntry = $apkZip.CreateEntry("classes.dex", [System.IO.Compression.CompressionLevel]::Optimal)
    $dstStream = $dexEntry.Open()
    $srcStream = [System.IO.File]::OpenRead($dexFile)
    try { $srcStream.CopyTo($dstStream) } finally { $srcStream.Dispose(); $dstStream.Dispose() }
} finally {
    $apkZip.Dispose()
}

Invoke-Checked $ZipAlign @("-f", "4", $UnsignedApk, $AlignedApk) "Zipalign APK"

$OutApk = Join-Path $ModAppDir "GearVoice.apk"
Invoke-Checked $Java @(
    "-Xmx1024M", "-jar", $ApkSignerJar,
    "sign",
    "--ks", $AppKeystore,
    "--ks-pass", "pass:gearvoicekey",
    "--min-sdk-version", "19",
    "--v1-signing-enabled", "true",
    "--v2-signing-enabled", "false",
    "--out", $OutApk,
    $AlignedApk
) "Sign APK (v1 JAR scheme for KitKat)"

# 6. Copy mod metadata, sign HMG-API mod stage, and zip
Copy-FileNormalizedLf (Join-Path $Root "mod\mod.json") (Join-Path $ModStage "mod.json")
Copy-FileNormalizedLf (Join-Path $Root "mod\settings.json") (Join-Path $ModStage "settings.json")

Invoke-Checked $Java @("-cp", $EngineClasses, "hmgapi.engine.Signing", "sign", $ModStage, $AuthorKey) "Sign HMG-API mod stage"
Invoke-Checked $Java @("-cp", $EngineClasses, "hmgapi.engine.Signing", "verify", $ModStage) "Verify HMG-API mod signature"

$ModZip = Join-Path $DistDir "$ModId-$Version.zip"
Create-ForwardSlashZip $ModStage $ModZip

# 7. Build NEMESIS package + USB stick ZIP
$NemesisPkgId = "hmgapi.$ModId"
$NemesisStage = Join-Path $BuildDir "nemesis-stage"
$NemesisScripts = Join-Path $NemesisStage "scripts"
$NemesisBin = Join-Path $NemesisStage "bin"
$NemesisMod = Join-Path $NemesisStage "mod"
New-Item -ItemType Directory -Force -Path $NemesisScripts, $NemesisBin, $NemesisMod | Out-Null

$TemplateIn = [System.IO.File]::ReadAllText((Join-Path $HmgApiRef "install\nemesis\mod\NEMESIS.data.in"), [System.Text.Encoding]::UTF8)
$Descriptor = $TemplateIn.
    Replace("@PACKAGE_ID@", $NemesisPkgId).
    Replace("@NAME@", $ModDisplayName).
    Replace("@PACKAGE_VERSION@", $Version).
    Replace("@SHORT_DESC@", "Gen5W gear voice announcer (8 voice packs, KR/EN) by Digilog-ELM").
    Replace("@DETAILED_DESC@", "Speaks the selected gear (P/R/N/D) with 8 selectable voice packs per gear and automatic Korean/English UI on Hyundai/Kia/Genesis Gen5W head units. Never changes any car volume. By Digilog-ELM.").
    Replace("@OS@", "any").
    Replace("@DEPENDS@", "hmgapi@>=1.0,!hmgapi.mq4-gear-voice")
Write-Utf8Lf (Join-Path $NemesisStage "NEMESIS.data") $Descriptor

foreach ($s in @("preinstall.sh", "postinstall.sh", "preuninstall.sh")) {
    Copy-FileNormalizedLf (Join-Path $HmgApiRef "install\nemesis\mod\scripts\$s") (Join-Path $NemesisScripts $s)
}
Copy-FileNormalizedLf (Join-Path $Root "mod\nemesis\bin\open.sh") (Join-Path $NemesisBin "open.sh")
Write-Utf8Lf (Join-Path $NemesisMod "id") "$ModId`n"
Copy-Item $ModZip (Join-Path $NemesisMod "package.zip") -Force

$UnitCmds = Join-Path $HmgApiRef "core\runtime\unit-commands.txt"
$AllScripts = @(Get-ChildItem $NemesisStage -Recurse -Filter "*.sh" | Select-Object -ExpandProperty FullName)
Invoke-Checked $Java (@("-cp", $EngineClasses, "hmgapi.engine.ScriptCheck", $UnitCmds) + $AllScripts) "Check shell scripts for KitKat mksh/toolbox compatibility"

$NemesisPkgZip = Join-Path $DistDir "$ModId-$Version-nemesis-package.zip"
Create-ForwardSlashZip $NemesisStage $NemesisPkgZip

$NemesisStickStage = Join-Path $BuildDir "nemesis-stick"
$NemesisStickPkgs = Join-Path $NemesisStickStage "packages"
New-Item -ItemType Directory -Force -Path $NemesisStickPkgs | Out-Null
Copy-Item $NemesisPkgZip (Join-Path $NemesisStickPkgs "$NemesisPkgId.zip") -Force
Write-Utf8Lf (Join-Path $NemesisStickStage "NEMESIS.data") "[nemesis]`nversion=1.0`ntype=install`npath=packages/$NemesisPkgId.zip`n"

$ReadmeKoPath = Join-Path $Root "README_KO.txt"
if (Test-Path $ReadmeKoPath) {
    Copy-FileNormalizedLf $ReadmeKoPath (Join-Path $NemesisStickStage "README_KO.txt")
}
$ReadmeIn = [System.IO.File]::ReadAllText((Join-Path $HmgApiRef "install\nemesis\mod\README.txt"), [System.Text.Encoding]::UTF8)
$ReadmeOut = $ReadmeIn.
    Replace("@NAME@", $ModDisplayName).
    Replace("@VERSION@", $Version).
    Replace("@PACKAGE_ID@", $NemesisPkgId) + "`nAuthor: Digilog-ELM`n"
Write-Utf8Lf (Join-Path $NemesisStickStage "README.txt") $ReadmeOut

$NemesisZip = Join-Path $DistDir "$ModId-$Version-nemesis.zip"
Create-ForwardSlashZip $NemesisStickStage $NemesisZip

# 8. Verification assertions
Write-Host "[Verify Artifacts]" -ForegroundColor Cyan
$XmlDump = & $Aapt dump xmltree $OutApk AndroidManifest.xml | Out-String
if ($LASTEXITCODE -ne 0) { throw "aapt dump xmltree failed" }
foreach ($req in @("MainActivity", "VoiceService", "BootReceiver")) {
    if ($XmlDump -notmatch [regex]::Escape($req)) {
        throw "Verification failed: '$req' missing from compiled AndroidManifest.xml"
    }
}
Write-Host "ok  APK manifest checks passed (MainActivity, VoiceService, BootReceiver)"

Invoke-Checked $Java @("-Xmx512M", "-jar", $ApkSignerJar, "verify", "--verbose", "--min-sdk-version", "19", $OutApk) "Verify APK v1 signature"

$svcArchive = [System.IO.Compression.ZipFile]::OpenRead($OutSvcJar)
try {
    if ($null -eq $svcArchive.GetEntry("classes.dex")) { throw "svc/gear-voice-svc.jar missing classes.dex" }
    Write-Host "ok  gear-voice-svc.jar: classes.dex present"
} finally {
    $svcArchive.Dispose()
}

foreach ($lfFile in (@(Get-ChildItem $NemesisStage -Recurse -Include "*.sh","NEMESIS.data","id") + @(Get-ChildItem $NemesisStickStage -Recurse -Include "NEMESIS.data","README.txt","README_KO.txt") + @(Get-ChildItem $ModStage -Filter "*.json"))) {
    $bytes = [System.IO.File]::ReadAllBytes($lfFile.FullName)
    if ($bytes -contains 13) { throw "CRLF found in $($lfFile.FullName)" }
}
Write-Host "ok  All scripts and descriptors strictly LF (0 CR bytes)"

foreach ($z in @($ModZip, $NemesisPkgZip, $NemesisZip)) {
    $za = [System.IO.Compression.ZipFile]::OpenRead($z)
    try {
        foreach ($e in $za.Entries) {
            if ($e.FullName.Contains('\')) { throw "Backslash ZIP entry '$($e.FullName)' in $z" }
        }
        Write-Host "ok  ZIP forward-slash entries clean: $(Split-Path -Leaf $z) ($($za.Entries.Count) entries)"
    } finally {
        $za.Dispose()
    }
}

# 9. Host simulation: install & plan through HMG-API Engine
$FakeRoot = Join-Path $BuildDir "host-sim"
New-Item -ItemType Directory -Force -Path "$FakeRoot\data\hmgapi\mods", "$FakeRoot\system\etc\permissions" | Out-Null
Write-Utf8Lf "$FakeRoot\props.txt" "ro.build.product=MQ4.KOR.S5W_M.V039.012.260902`nro.build.version.release=4.4.2`nro.board.platform=tcc803x`n"
$prevRoot = $env:HMGAPI_ROOT
$prevHost = $env:HMGAPI_HOST
$prevProd = $env:HMGAPI_PRODUCT
try {
    $env:HMGAPI_ROOT = $FakeRoot
    $env:HMGAPI_HOST = "1"
    $env:HMGAPI_PRODUCT = "MQ4.KOR.S5W_M.V039.012.260902"
    $instOut = & $Java -cp $EngineClasses hmgapi.engine.Engine install $ModZip 2>&1 | Out-String
    if ($LASTEXITCODE -ne 0) { throw "Engine host install failed:`n$instOut" }
    $planOut = & $Java -cp $EngineClasses hmgapi.engine.Engine plan 2>&1 | Out-String
    if ($LASTEXITCODE -ne 0) { throw "Engine host plan failed:`n$planOut" }
    if ($planOut -match "(?m)^problem ") { throw "Engine host plan reported problems:`n$planOut" }
    Write-Host "ok  HMG-API Engine host install & plan clean for MQ4.KOR"
} finally {
    $env:HMGAPI_ROOT = $prevRoot
    $env:HMGAPI_HOST = $prevHost
    $env:HMGAPI_PRODUCT = $prevProd
}

# 10. Host JVM unit tests
$HostTestDir = Join-Path $BuildDir "host-test-classes"
New-Item -ItemType Directory -Force -Path $HostTestDir | Out-Null
$TestSrc = Join-Path $Root "tests\host\GearVoiceHostTest.java"
Invoke-Checked $Javac @(
    "--release", "8", "-encoding", "UTF-8", "-Xlint:-options", "-nowarn",
    "-cp", "$AndroidJar;$SvcClasses;$AppClasses;$ClientClasses",
    "-d", $HostTestDir,
    $TestSrc
) "Compile host unit tests"

Invoke-Checked $Java @("-cp", "$HostTestDir;$SvcClasses;$AppClasses;$ClientClasses;$AndroidJar", "com.mq4.gearvoice.svc.GearVoiceHostTest") "Run host unit tests"

Write-Host "`nBUILD SUCCEEDED" -ForegroundColor Green
Write-Host "  HMG-API Mod ZIP     : $ModZip"
Write-Host "  NEMESIS Package ZIP : $NemesisPkgZip"
Write-Host "  NEMESIS USB ZIP     : $NemesisZip"
