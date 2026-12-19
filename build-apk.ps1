[CmdletBinding()]
param(
    [switch]$Current,
    [switch]$SkipTests
)

$ErrorActionPreference = 'Stop'
$root = $PSScriptRoot
$versionFile = Join-Path $root 'build-number.txt'

if (-not (Test-Path -LiteralPath $versionFile)) {
    Set-Content -LiteralPath $versionFile -Value '0' -Encoding ascii
}
$lastText = (Get-Content -LiteralPath $versionFile -Raw).Trim()
$last = 0
if (-not [int]::TryParse($lastText, [ref]$last) -or $last -lt 0) {
    throw "build-number.txt must contain a non-negative integer (found '$lastText')."
}

$build = if ($Current) { $last } else { $last + 1 }
if ($build -lt 0) {
    throw 'The build number must be zero or greater.'
}
$version = [string]::Format([Globalization.CultureInfo]::InvariantCulture, '{0:0.00}', 0.5 + $build / 100.0)
$releaseName = "PowerFTP-kotlin-$version.apk"
$debugName = "PowerFTP-kotlin-$version-debug.apk"

if (-not $env:JAVA_HOME) {
    $jbr = 'C:\Program Files\Android\Android Studio\jbr'
    if (Test-Path -LiteralPath $jbr) { $env:JAVA_HOME = $jbr }
}

Write-Host "==> build $build, version $version ($releaseName)"
Push-Location $root
try {
    $tasks = @(':app:assembleRelease', ':app:assembleDebug')
    if (-not $SkipTests) { $tasks += ':app:testDebugUnitTest' }
    & (Join-Path $root 'gradlew.bat') @tasks "-PbuildNumber=$build"
    if ($LASTEXITCODE -ne 0) {
        throw "Gradle build failed with exit code $LASTEXITCODE. build-number.txt was not advanced."
    }
} finally {
    Pop-Location
}

$releaseApk = Join-Path $root 'app\build\outputs\apk\release\app-release.apk'
$debugApk = Join-Path $root 'app\build\outputs\apk\debug\app-debug.apk'
if (-not (Test-Path -LiteralPath $releaseApk)) { throw "Release APK was not produced: $releaseApk" }
if (-not (Test-Path -LiteralPath $debugApk)) { throw "Debug APK was not produced: $debugApk" }

# Only advance the stored build number after a fully successful build.
[IO.File]::WriteAllText($versionFile, "$build`n", (New-Object System.Text.UTF8Encoding($false)))

$dist = Join-Path $root 'dist'
New-Item -ItemType Directory -Force -Path $dist | Out-Null
Get-ChildItem -LiteralPath $dist -Filter 'PowerFTP-kotlin-*' -File -ErrorAction SilentlyContinue | Remove-Item -Force
Copy-Item -LiteralPath $releaseApk -Destination (Join-Path $dist $releaseName) -Force
Copy-Item -LiteralPath $debugApk -Destination (Join-Path $dist $debugName) -Force

$releaseHash = (Get-FileHash -LiteralPath (Join-Path $dist $releaseName) -Algorithm SHA256).Hash.ToLowerInvariant()
$debugHash = (Get-FileHash -LiteralPath (Join-Path $dist $debugName) -Algorithm SHA256).Hash.ToLowerInvariant()
$sums = "SHA256 ($releaseName)  $releaseHash`r`nSHA256 ($debugName)  $debugHash"
[IO.File]::WriteAllText((Join-Path $dist 'SHA256SUMS.txt'), $sums + "`r`n", (New-Object System.Text.UTF8Encoding($false)))
[IO.File]::WriteAllText((Join-Path $dist "$releaseName.sha256"), "$releaseHash  $releaseName`n", (New-Object System.Text.UTF8Encoding($false)))
[IO.File]::WriteAllText((Join-Path $dist "$debugName.sha256"), "$debugHash  $debugName`n", (New-Object System.Text.UTF8Encoding($false)))

Write-Host "Built build $build, version $version"
Write-Host "  dist\$releaseName"
Write-Host "  dist\$debugName"
Write-Host "  SHA256 $releaseHash"
