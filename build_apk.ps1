param(
    [switch]$Release
)

$ErrorActionPreference = "Stop"

$ProjectDir = Split-Path -Parent $MyInvocation.MyCommand.Path
Set-Location $ProjectDir

# Force Gradle cache onto project directory
if (-not $env:JAVA_HOME -or -not (Test-Path "$env:JAVA_HOME\bin\java.exe")) {
    $jdkCandidates = @(
        "D:\Java\jdk-21",
        "$env:ProgramFiles\Java\jdk-21",
        "$env:ProgramFiles\Android\Android Studio\jbr"
    )
    foreach ($cand in $jdkCandidates) {
        if (Test-Path "$cand\bin\java.exe") {
            $env:JAVA_HOME = $cand
            break
        }
    }
}
if (-not $env:ANDROID_HOME -or -not (Test-Path $env:ANDROID_HOME)) {
    $sdkCandidates = @(
        $env:ANDROID_SDK_ROOT,
        "$env:LOCALAPPDATA\Android\Sdk"
    )
    foreach ($cand in $sdkCandidates) {
        if ($cand -and (Test-Path $cand)) {
            $env:ANDROID_HOME = $cand
            break
        }
    }
}
$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME
$env:GRADLE_USER_HOME = Join-Path $ProjectDir ".gradle"
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"

if (-not (Test-Path "$env:JAVA_HOME\bin\java.exe")) {
    throw "未找到 JDK 21: $env:JAVA_HOME"
}
if (-not (Test-Path "$env:ANDROID_HOME\platforms\android-34")) {
    throw "未找到 Android SDK 34: $env:ANDROID_HOME\platforms\android-34"
}

$WrapperDir = Join-Path $ProjectDir "gradle\wrapper"
$WrapperJar = Join-Path $WrapperDir "gradle-wrapper.jar"
if (-not (Test-Path $WrapperJar)) {
    New-Item -ItemType Directory -Force -Path $WrapperDir | Out-Null
    Write-Host "正在下载 gradle-wrapper.jar..." -ForegroundColor Cyan
    $urls = @(
        "https://raw.githubusercontent.com/gradle/gradle/v8.7.0/gradle/wrapper/gradle-wrapper.jar",
        "https://github.com/gradle/gradle/raw/v8.7.0/gradle/wrapper/gradle-wrapper.jar"
    )
    $downloaded = $false
    foreach ($u in $urls) {
        try {
            Invoke-WebRequest -Uri $u -OutFile $WrapperJar -TimeoutSec 30
            if ((Get-Item $WrapperJar).Length -gt 10000) {
                $downloaded = $true
                break
            }
        } catch {
            Write-Warning "下载失败 ($u): $_"
        }
    }
    if (-not $downloaded) {
        throw "无法下载 gradle-wrapper.jar，请检查网络连接。"
    }
}

$task = if ($Release) { "assembleRelease" } else { "assembleDebug" }
Write-Host "开始构建 APK ($task)..." -ForegroundColor Cyan
& "$ProjectDir\gradlew.bat" $task --no-daemon --console=plain
if ($LASTEXITCODE -ne 0) {
    throw "Gradle 构建失败，退出码: $LASTEXITCODE"
}

$apkSource = if ($Release) {
    Join-Path $ProjectDir "app\build\outputs\apk\release\app-release-unsigned.apk"
} else {
    Join-Path $ProjectDir "app\build\outputs\apk\debug\app-debug.apk"
}

if (-not (Test-Path $apkSource)) {
    throw "未找到生成的 APK: $apkSource"
}

$DistDir = Join-Path $ProjectDir "dist"
New-Item -ItemType Directory -Force -Path $DistDir | Out-Null
$ApkDest = Join-Path $DistDir "ChangjiangYuketangHelper.apk"
Copy-Item -Path $apkSource -Destination $ApkDest -Force

$fileInfo = Get-Item $ApkDest
$sizeMb = [math]::Round($fileInfo.Length / 1MB, 2)
$hash = (Get-FileHash $ApkDest -Algorithm SHA256).Hash

Write-Host ""
Write-Host "========================================" -ForegroundColor Green
Write-Host "APK 构建成功！" -ForegroundColor Green
Write-Host "输出路径: $ApkDest" -ForegroundColor Yellow
Write-Host "文件大小: $sizeMb MB"
Write-Host "SHA256  : $hash"
Write-Host "========================================" -ForegroundColor Green
