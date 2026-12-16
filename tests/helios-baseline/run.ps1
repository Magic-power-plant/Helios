param(
    [ValidatePattern('^[A-Za-z0-9_-]+$')]
    [string]$Run = (Get-Date -Format 'yyyyMMdd-HHmmss'),
    [string]$SnapshotRun = 'part1',
    [ValidateRange(1, 10)]
    [int]$Repeats = 3,
    [ValidateSet('vulkan', 'opengl')]
    [string]$Backend = 'vulkan',
    [ValidateRange(1, 260)]
    [int]$FrameLimit = 260,
    [ValidateRange(1, 100000)]
    [int]$Frames = 0,
    [switch]$Jfr,
    [switch]$TerrainProfile,
    [switch]$GpuChunkCulling,
    [switch]$SyncValidation,
    [switch]$SweepCamera,
    [switch]$OverlayLifecycle,
    [ValidateSet('off', 'control', 'candidate')]
    [string]$RendererExperiment = 'off',
    [ValidateRange(2, 32)]
    [int]$RenderDistance = 6
)
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
$utf8 = [System.Text.UTF8Encoding]::new($false)
[Console]::InputEncoding = $utf8
[Console]::OutputEncoding = $utf8
$OutputEncoding = $utf8
$repo = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$root = Join-Path $repo "run/helios-baseline/$Run"
if ($GpuChunkCulling) { $SyncValidation = $true }
if ($OverlayLifecycle) {
    if ($Backend -ne 'vulkan') { throw 'Overlay lifecycle verification requires Vulkan' }
    $SyncValidation = $true
}
if ($RendererExperiment -ne 'off') {
    if ($Backend -ne 'vulkan' -or $SweepCamera -or $GpuChunkCulling -or $RenderDistance -lt 4) {
        throw 'Renderer experiments require Vulkan, fixed camera, CPU culling and visible clouds'
    }
    $TerrainProfile = $SyncValidation = $Jfr = $true
    if ($Frames -eq 0) { $Frames = 720 }
}
if ($Frames -eq 0) { $Frames = if ($Jfr) { 20000 } else { 720 } }

function Get-SaveManifest([string]$Directory) {
    Get-ChildItem -LiteralPath $Directory -File -Recurse | Sort-Object FullName | ForEach-Object {
        $relative = $_.FullName.Substring($Directory.Length + 1).Replace('\','/')
        "$((Get-FileHash -LiteralPath $_.FullName -Algorithm SHA256).Hash)  $relative"
    }
}

function Get-Median([double[]]$Values) {
    $sorted = @($Values | Sort-Object)
    $middle = [Math]::Floor($sorted.Count / 2)
    if ($sorted.Count % 2 -eq 0) { return ($sorted[$middle - 1] + $sorted[$middle]) / 2 }
    return $sorted[$middle]
}

$snapshot = $null
$sourceManifest = @()
if ($SnapshotRun) {
    $snapshot = Join-Path $repo "run/render-baseline/$SnapshotRun/prepare/saves/Baseline"
    if (!(Test-Path -LiteralPath "$snapshot/level.dat")) { throw "No source save at $snapshot" }
    $sourceManifest = @(Get-SaveManifest $snapshot)
}

Push-Location $repo
try {
    New-Item -ItemType Directory -Path $root | Out-Null
    $summaries = @()
    for ($repeat = 1; $repeat -le $Repeats; $repeat++) {
        $stage = "$Backend-$repeat"
        $directory = Join-Path $root $stage
        New-Item -ItemType Directory -Path $directory | Out-Null
        if ($snapshot) {
            New-Item -ItemType Directory -Path "$directory/saves" | Out-Null
            Copy-Item -LiteralPath $snapshot -Destination "$directory/saves/Baseline" -Recurse
            $sourceManifest | Set-Content -LiteralPath "$directory/save.sha256" -Encoding UTF8
        }

        $log = Join-Path $directory 'gradle.log'
        Write-Host "Running $stage ($log)"
        $exitCode = 0
        $previousErrorActionPreference = $ErrorActionPreference
        try {
            $ErrorActionPreference = 'Continue'
            & .\gradlew.bat --offline -PwithCreate=false `
                -I tests/helios-baseline/probe.init.gradle `
                "-PheliosBaselineRun=$Run" "-PheliosBaselineRepeat=$repeat" `
                "-PheliosBaselineBackend=$Backend" "-PheliosBaselineFrameLimit=$FrameLimit" `
                "-PheliosBaselineFrames=$Frames" "-PheliosBaselineJfr=$($Jfr.IsPresent)" `
                "-PterrainProfile=$($TerrainProfile.IsPresent)" "-PgpuChunkCulling=$($GpuChunkCulling.IsPresent)" `
                "-PsyncValidation=$($SyncValidation.IsPresent)" "-PbaselineDistance=$RenderDistance" "-PbaselineSweep=$($SweepCamera.IsPresent)" `
                "-PrendererExperiment=$RendererExperiment" "-PoverlayLifecycle=$($OverlayLifecycle.IsPresent)" runClient 2>&1 | Out-File -LiteralPath $log -Encoding UTF8
            $exitCode = $LASTEXITCODE
        } finally {
            $ErrorActionPreference = $previousErrorActionPreference
        }
        if ($exitCode -ne 0) {
            Get-Content -LiteralPath $log -Encoding UTF8 -Tail 40
            throw "Gradle failed in $stage ($exitCode)"
        }
        if ($OverlayLifecycle) {
            foreach ($name in 'hud','resized','reloaded') {
                if (!(Test-Path -LiteralPath "$directory/$name.png")) { throw "Missing overlay checkpoint $name" }
            }
        }
        if ($SyncValidation -and !(Select-String -Path $log -Encoding UTF8 -Pattern 'VULKANMOD_VALIDATION_FINAL warnings=[0-9]+ errors=0 ' -Quiet)) { throw 'Validation did not finish cleanly' }
        if ($RendererExperiment -ne 'off') {
            $startup = Get-Content -Raw -Encoding UTF8 -LiteralPath "$directory/startup.json" | ConvertFrom-Json
            foreach ($scene in 'PARTICLES','ITEMS','CHESTS','WEATHER','CLOUDS') {
                & "$PSScriptRoot/verify.ps1" -Root "$directory/$scene" -Backend $Backend -FrameLimit $FrameLimit -Frames $Frames -Jfr True -RenderDistance $RenderDistance -Scene $scene
                if (!(Test-Path -LiteralPath "$directory/${scene}_performance.json")) { throw "Missing profile for $scene" }
            }
            $summaries += [ordered]@{ run = $stage; startup = $startup }
            continue
        }
        & "$PSScriptRoot/verify.ps1" -Root $directory -Backend $Backend -FrameLimit $FrameLimit -Frames $Frames -Jfr $($Jfr.IsPresent) -RenderDistance $RenderDistance
        if ($TerrainProfile -and !(Test-Path "$directory/terrain_performance.json")) { throw 'Missing terrain profile' }
        if ($GpuChunkCulling -and !(Select-String -Path $log -Encoding UTF8 -SimpleMatch 'GPU_CHUNK_CULLING final state=ACTIVE' -Quiet)) { throw 'GPU culling failed verification' }
        $capture = Get-Content -Raw -Encoding UTF8 -LiteralPath "$directory/capture.json" | ConvertFrom-Json
        $summaries += [ordered]@{
            run = $stage
            summary = $capture.summary
            gpu = $capture.gpu
            driver = $capture.driver
            worldCamera = $capture.worldCamera
            entities = $capture.entities
            jfr = if ($Jfr) { $capture.jfr } else { $null }
        }
    }

    if ($snapshot -and (Compare-Object $sourceManifest @(Get-SaveManifest $snapshot))) {
        throw "Source save changed during baseline run: $snapshot"
    }
    $aggregate = [ordered]@{}
    if ($RendererExperiment -eq 'off') {
        foreach ($metric in 'medianFrameMs', 'p95FrameMs', 'meanFrameMs', 'medianFps', 'meanAllocatedBytes') {
            $aggregate[$metric] = Get-Median @($summaries | ForEach-Object { [double]$_.summary.$metric })
        }
    }
    $result = [ordered]@{
        revision = (git rev-parse HEAD)
        changes = @(git status --short -- build.gradle gradle/client-probes.gradle src tests/helios-baseline tests/jfr)
        snapshotRun = $SnapshotRun
        repeats = $Repeats
        rendererExperiment = $RendererExperiment
        overlayLifecycle = $OverlayLifecycle.IsPresent
        backend = $Backend
        frameLimit = $FrameLimit
        frames = $Frames
        jfr = $Jfr.IsPresent
        gpuChunkCulling = $GpuChunkCulling.IsPresent
        syncValidation = $SyncValidation.IsPresent
        terrainProfile = $TerrainProfile.IsPresent
        renderDistance = $RenderDistance
        sweepCamera = $SweepCamera.IsPresent
        drivers = @(Get-CimInstance Win32_VideoController | Select-Object Name,DriverVersion)
        summary = $aggregate
        runs = $summaries
    }
    $result | ConvertTo-Json -Depth 10 | Set-Content -LiteralPath "$root/baseline.json" -Encoding UTF8
    Write-Host "Helios baseline evidence: $root/baseline.json"
} finally {
    Pop-Location
}
