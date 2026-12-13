param(
    [ValidatePattern('^[A-Za-z0-9_-]+$')]
    [string]$Run = (Get-Date -Format 'yyyyMMdd-HHmmss'),
    [ValidatePattern('^[A-Za-z0-9_-]+$')]
    [string]$SnapshotRun,
    [int]$Device = 0,
    [switch]$Lifecycle
)
$ErrorActionPreference = 'Stop'
$utf8 = [System.Text.UTF8Encoding]::new($false)
[Console]::InputEncoding = $utf8
[Console]::OutputEncoding = $utf8
$OutputEncoding = $utf8
$repo = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$root = Join-Path $repo "run/render-baseline/$Run"

function Invoke-BaselineGradle([string]$Stage, [string[]]$Arguments) {
    $log = Join-Path $root "$Stage.log"
    Write-Host "Running $Stage ($log)"
    & .\gradlew.bat --offline @Arguments 2>&1 | Out-File -LiteralPath $log -Encoding UTF8
    if ($LASTEXITCODE -ne 0) {
        Get-Content -LiteralPath $log -Encoding UTF8 -Tail 32
        throw "Gradle failed in $Stage ($LASTEXITCODE)"
    }
}

function Start-BaselineClient([string]$Stage) {
    $arguments = @('-I', 'tests/render-baseline/probe.init.gradle', "-PbaselineRun=$Run",
        "-PbaselineStage=$Stage", "-PbaselineDevice=$Device", 'runClient')
    if ($Lifecycle) { $arguments += @('-PbaselineLifecycle', '-PbaselineValidation') }
    Invoke-BaselineGradle $Stage $arguments
    if (!(Test-Path -LiteralPath "$root/$Stage/capture.json")) { throw "Incomplete capture in $Stage" }
}

function Get-SaveManifest([string]$Directory) {
    if (!(Test-Path -LiteralPath "$Directory/level.dat")) { throw "No level.dat under $Directory" }
    Get-ChildItem -LiteralPath $Directory -File -Recurse | Sort-Object FullName | ForEach-Object {
        $relative = $_.FullName.Substring($Directory.Length + 1).Replace('\','/')
        "$((Get-FileHash -LiteralPath $_.FullName -Algorithm SHA256).Hash)  $relative"
    }
}

Push-Location $repo
try {
    New-Item -ItemType Directory -Path $root | Out-Null
    Invoke-BaselineGradle 'scan' @('-I', 'tests/render-baseline/scan.init.gradle', "-PbaselineOutput=$root", 'scanRenderBaseline')
    if (!$SnapshotRun) {
        Start-BaselineClient 'prepare'
        $SnapshotRun = $Run
    }
    $snapshot = Join-Path $repo "run/render-baseline/$SnapshotRun/prepare/saves/Baseline"
    $manifest = @(Get-SaveManifest $snapshot)
    if ($SnapshotRun -ne $Run) {
        $original = Get-Content -LiteralPath "run/render-baseline/$SnapshotRun/save.sha256" -Encoding UTF8
        if (Compare-Object $original $manifest) { throw "Source save changed since $SnapshotRun" }
    }
    $manifest | Set-Content -LiteralPath "$root/save.sha256" -Encoding UTF8
    foreach ($stage in 'opengl','vulkan') {
        $saves = New-Item -ItemType Directory -Path "$root/$stage/saves"
        Copy-Item -LiteralPath $snapshot -Destination $saves.FullName -Recurse
        $copy = @(Get-SaveManifest "$root/$stage/saves/Baseline")
        if (Compare-Object $manifest $copy) { throw "Save copy mismatch in $stage" }
        Start-BaselineClient $stage
    }
    & "$PSScriptRoot/verify.ps1" -Root $root -SnapshotRun $SnapshotRun
    if ($Lifecycle) {
        & "$PSScriptRoot/verify-lifecycle.ps1" -Root $root
    }
} finally {
    Pop-Location
}
