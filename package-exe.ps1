param(
    [switch]$DownloadWix
)

$ErrorActionPreference = "Continue"
$root = Split-Path -Parent $MyInvocation.MyCommand.Path
Set-Location $root

# Locate the JDK that is currently active.
$javaHomeLine = & java -XshowSettings:properties -version 2>&1 |
    Select-String -Pattern 'java.home =' | Select-Object -First 1
if (-not $javaHomeLine) {
    throw "未找到 java，请安装 JDK 17 或更高版本。"
}
$javaHome = ($javaHomeLine.ToString() -split '=', 2)[1].Trim()
$jdkBin = Join-Path $javaHome "bin"
$javac = Join-Path $jdkBin "javac.exe"
$jarTool = Join-Path $jdkBin "jar.exe"
$jlink = Join-Path $jdkBin "jlink.exe"
$jpackage = Join-Path $jdkBin "jpackage.exe"
foreach ($tool in @($javac, $jarTool, $jlink, $jpackage)) {
    if (-not (Test-Path $tool)) {
        throw "当前 JDK 缺少 $tool，请使用完整 JDK 17+。"
    }
}

$appVersion = "3.3.0"
$appName = "CasualGames"
$assetIcon = Join-Path $root "assets\app.ico"
$portableDir = Join-Path $root "dist\windows"
$portableApp = Join-Path $portableDir $appName
$portableZip = Join-Path $portableDir "$appName-portable.zip"

Write-Host "==> 编译 / 打包 jar"
if (Test-Path "build\classes") { Remove-Item "build\classes" -Recurse -Force }
New-Item -ItemType Directory -Force "build\classes" | Out-Null
New-Item -ItemType Directory -Force "dist" | Out-Null
$sources = Get-ChildItem "src\main\java" -Recurse -Filter "*.java" |
    ForEach-Object { $_.FullName }
& $javac --release 17 -encoding UTF-8 -d "build\classes" $sources
if ($LASTEXITCODE -ne 0) { throw "javac 编译失败" }
& $jarTool --create --file "dist\CasualGames.jar" --main-class com.game.Main -C "build\classes" .
if ($LASTEXITCODE -ne 0) { throw "jar 打包失败" }

Write-Host "==> 生成精简 Java 运行时"
if (Test-Path "build\runtime") { Remove-Item "build\runtime" -Recurse -Force }
& $jlink --add-modules java.base,java.desktop --strip-debug --no-header-files `
    --no-man-pages --compress=2 --output "build\runtime"
if ($LASTEXITCODE -ne 0) { throw "jlink 失败" }

Write-Host "==> 准备 jpackage 输入"
if (Test-Path "build\jpackage-input") { Remove-Item "build\jpackage-input" -Recurse -Force }
New-Item -ItemType Directory -Force "build\jpackage-input" | Out-Null
Copy-Item "dist\CasualGames.jar" "build\jpackage-input\CasualGames.jar"
if (Test-Path $portableApp) { Remove-Item $portableApp -Recurse -Force }
New-Item -ItemType Directory -Force $portableDir | Out-Null
if (Test-Path "build\jpackage-temp") { Remove-Item "build\jpackage-temp" -Recurse -Force }

Write-Host "==> 生成便携版 exe（含运行时）"
& $jpackage --type app-image --name $appName --app-version $appVersion `
    --input "build\jpackage-input" --main-jar CasualGames.jar --main-class com.game.Main `
    --runtime-image "build\runtime" --dest $portableDir --icon $assetIcon `
    --vendor "ziyuan77-gev" --description "16 casual mini games" `
    --java-options "-Xmx512m" --temp "build\jpackage-temp"
if ($LASTEXITCODE -ne 0) { throw "jpackage app-image 失败" }

if (Test-Path $portableZip) { Remove-Item $portableZip -Force }
Write-Host "==> 压缩便携版"
Compress-Archive -Path $portableApp -DestinationPath $portableZip -Force

# Locate WiX 3 (candle.exe / light.exe). It is only needed for the installer.
$wixHome = $env:WIX_HOME
if (-not $wixHome -or -not (Test-Path (Join-Path $wixHome "candle.exe"))) {
    $localWix = Join-Path $root "build\wix"
    if (Test-Path (Join-Path $localWix "candle.exe")) {
        $wixHome = $localWix
    }
}
if (-not $wixHome) {
    $candle = Get-Command candle.exe -ErrorAction SilentlyContinue
    if ($candle) { $wixHome = Split-Path -Parent $candle.Source }
}
if (-not $wixHome -and $DownloadWix) {
    Write-Host "==> 下载 WiX 3.14 构建工具"
    $wixZip = Join-Path $root "build\wix314-binaries.zip"
    $wixDir = Join-Path $root "build\wix"
    New-Item -ItemType Directory -Force (Split-Path $wixZip) | Out-Null
    Invoke-WebRequest -UseBasicParsing `
        -Uri "https://github.com/wixtoolset/wix3/releases/download/wix3141rtm/wix314-binaries.zip" `
        -OutFile $wixZip
    if (Test-Path $wixDir) { Remove-Item $wixDir -Recurse -Force }
    Expand-Archive -Path $wixZip -DestinationPath $wixDir -Force
    $wixHome = $wixDir
}

if ($wixHome -and (Test-Path (Join-Path $wixHome "candle.exe"))) {
    Write-Host "==> 生成 Windows 安装包 exe"
    $env:PATH = "$wixHome;$env:PATH"
    $installer = Join-Path $portableDir "$appName-$appVersion.exe"
    if (Test-Path $installer) { Remove-Item $installer -Force }
    if (Test-Path "build\jpackage-installer-temp") {
        Remove-Item "build\jpackage-installer-temp" -Recurse -Force
    }
    & $jpackage --type exe --name $appName --app-version $appVersion `
        --input "build\jpackage-input" --main-jar CasualGames.jar --main-class com.game.Main `
        --runtime-image "build\runtime" --dest $portableDir --icon $assetIcon `
        --vendor "ziyuan77-gev" --description "16 casual mini games" `
        --copyright "ziyuan77-gev" --java-options "-Xmx512m" `
        --win-per-user-install --win-dir-chooser --win-shortcut --win-menu `
        --win-menu-group CasualGames `
        --win-upgrade-uuid 8f4c62a4-2c4e-4f95-ae7b-1e58c6abf6b2 `
        --temp "build\jpackage-installer-temp"
    if ($LASTEXITCODE -ne 0) { throw "jpackage exe 安装包失败" }
    Write-Host "安装包: $installer"
} else {
    Write-Warning "未找到 WiX 3（candle.exe / light.exe），已跳过安装包。"
    Write-Warning "可安装 WiX 3.14 后重试，或运行: .\package-exe.ps1 -DownloadWix"
}

Write-Host ""
Write-Host "完成："
Write-Host "  便携版文件夹 : $portableApp"
Write-Host "  便携版压缩包 : $portableZip"
if (Test-Path (Join-Path $portableDir "$appName-$appVersion.exe")) {
    Write-Host "  安装包 exe   : $(Join-Path $portableDir "$appName-$appVersion.exe")"
}
