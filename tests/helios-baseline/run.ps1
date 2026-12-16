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
    [switch]$FrameTiming,
    [ValidateRange(2, 5)]
    [int]$FrameQueueSize = 2,
    [ValidateSet('auto', 'immediate', 'mailbox', 'fifo')]
    [string]$PresentMode = 'auto',
    [switch]$GpuChunkCulling,
    [switch]$CpuIndirect,
    [switch]$SectionScheduling,
    [switch]$StaticMeshes,
    [switch]$ChestGrid,
    [switch]$QueueStress,
    [switch]$GraphReuse,
    [switch]$GraphVerify,
    [switch]$GraphStress,
    [switch]$SyncValidation,
    [switch]$SweepCamera,
    [switch]$OverlayLifecycle,
    [switch]$ParticlesOnly,
    [ValidateSet('off', 'control', 'reuse', 'packed', 'candidate')]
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
if ($CpuIndirect -and $GpuChunkCulling) { throw 'Select one indirect command source' }
if ($CpuIndirect -or $SectionScheduling -or $StaticMeshes -or $ChestGrid -or $QueueStress) {
    if ($Backend -ne 'vulkan') { throw 'P1 experiments require Vulkan' }
    $TerrainProfile = $true
}
if ($QueueStress) {
    if ($GraphStress -or $ChestGrid -or $SweepCamera -or $RendererExperiment -ne 'off') { throw 'Queue stress requires a dedicated run' }
    if ($Frames -eq 0) { $Frames = 1800 }
    if ($Frames -lt 1440) { throw 'Queue stress needs at least 1440 frames' }
}
if ($GpuChunkCulling) { $SyncValidation = $true }
if ($GraphVerify) { $GraphReuse = $TerrainProfile = $SyncValidation = $true }
if ($GraphStress) {
    if ($SweepCamera -or $RendererExperiment -ne 'off' -or $Backend -ne 'vulkan') { throw 'Graph stress requires a dedicated Vulkan run' }
    if ($Frames -eq 0) { $Frames = 1440 }
    if ($Frames -lt 1200) { throw 'Graph stress needs at least 1200 frames' }
    $TerrainProfile = $SyncValidation = $true
}
if ($OverlayLifecycle) {
    if ($Backend -ne 'vulkan') { throw 'Overlay lifecycle verification requires Vulkan' }
    $SyncValidation = $true
}
if ($ParticlesOnly -and $RendererExperiment -eq 'off') { throw 'Select a renderer experiment for -ParticlesOnly' }
if ($RendererExperiment -ne 'off') {
    if ($Backend -ne 'vulkan' -or $SweepCamera -or $GpuChunkCulling -or $RenderDistance -lt 4) {
        throw 'Renderer experiments require Vulkan, fixed camera, CPU culling and visible clouds'
    }
    $TerrainProfile = $SyncValidation = $Jfr = $true
    if ($Frames -eq 0) { $Frames = 720 }
}
if ($Frames -eq 0) { $Frames = if ($Jfr) { 20000 } else { 720 } }
$measureTiming = $FrameTiming -or $TerrainProfile -or $PresentMode -ne 'auto'
if ($Backend -ne 'vulkan' -and ($measureTiming -or $PSBoundParameters.ContainsKey('FrameQueueSize'))) {
    throw 'Frame timing, present mode and frame queue experiments require Vulkan'
}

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

function Get-FrameTiming([string]$Directory, $Capture) {
    $timingData = Get-Content -Raw -Encoding UTF8 -LiteralPath "$Directory/terrain_performance.json" | ConvertFrom-Json
    if ($timingData.frames.Count -ne $Frames -or $timingData.frameQueueSize -ne $Capture.frameQueueSize -or
        $timingData.presentMode -ne $Capture.presentMode) { throw 'Inconsistent frame timing profile' }

    $medians = [ordered]@{}
    $p95 = [ordered]@{}
    foreach ($section in 'FRAME_FENCE_WAIT', 'FRAME_ACQUIRE', 'FRAME_SUBMIT', 'FRAME_PRESENT') {
        $index = [Array]::IndexOf($timingData.cpuSections, $section)
        if ($index -lt 0) { throw "Missing CPU section $section" }
        $times = foreach ($frame in $timingData.frames) {
            if ($frame.cpuCalls[$index] -ne 1 -or $frame.cpuNs[$index] -lt 0) {
                throw "Invalid $section at frame $($frame.index)"
            }
            $frame.cpuNs[$index] / 1e6
        }
        $medians[$section] = Get-Median $times
        $p95[$section] = @($times | Sort-Object)[[Math]::Ceiling($Frames * 0.95) - 1]
    }
    if ($timingData.timestampCapability -eq 'available') {
        foreach ($label in 'full_frame', 'main_pass') {
            $times = foreach ($frame in $timingData.frames) {
                $index = [Array]::IndexOf($frame.labels, $label)
                if (!$frame.gpuComplete -or $index -lt 0 -or $frame.gpuMs[$index] -lt 0) {
                    throw "Invalid $label at frame $($frame.index)"
                }
                $frame.gpuMs[$index]
            }
            $medians[$label] = Get-Median $times
        }
        $gaps = foreach ($frame in $timingData.frames) {
            $full = [Array]::IndexOf($frame.labels, 'full_frame')
            $main = [Array]::IndexOf($frame.labels, 'main_pass')
            $frame.gpuMs[$full] - $frame.gpuMs[$main]
        }
        $medians['fullMinusMain'] = Get-Median $gaps
    }
    $result = [ordered]@{ timestampCapability = $timingData.timestampCapability; medianMs = $medians; p95Ms = $p95 }
    if ($TerrainProfile) {
        $passTotals = [ordered]@{}
        foreach ($metric in 'PASS_BEGIN', 'PASS_END', 'MAIN_CLEAR_COMMANDS', 'OFFSCREEN_CLEAR_COMMANDS',
                'TARGET_CLEARS_REUSED', 'IMAGE_READBACKS', 'FLUSHES') {
            $metricIndex = [Array]::IndexOf($timingData.metrics, $metric)
            if ($metricIndex -lt 0) { throw "Missing pass metric $metric" }
            $total = 0L
            foreach ($frame in $timingData.frames) { $total += $frame.counts[$metricIndex] }
            $passTotals[$metric] = $total
        }
        $result.passTotals = $passTotals
        $index = [Array]::IndexOf($timingData.cpuSections, 'SECTION_GRAPH')
        $parityIndex = [Array]::IndexOf($timingData.metrics, 'GRAPH_PARITY_CHECKS')
        if ($index -lt 0 -or $parityIndex -lt 0) { throw 'Missing graph counters' }
        $totals = [ordered]@{}
        foreach ($reason in $timingData.graphReasons) { $totals[$reason] = 0 }
        $checks = $calls = $oldest = 0
        $graphTimes = foreach ($frame in $timingData.frames) {
            $checks += $frame.counts[$parityIndex]
            $calls += $frame.cpuCalls[$index]
            $oldest = [Math]::Max([long]$oldest, [long]$frame.oldestDirtyNs)
            for ($i = 0; $i -lt $timingData.graphReasons.Count; $i++) {
                $totals[$timingData.graphReasons[$i]] += $frame.graphRequests[$i]
            }
            $frame.cpuNs[$index] / 1e6
        }
        if ($GraphVerify -and $checks -eq 0) { throw 'No cached graph was compared' }
        $sortedTimes = @($graphTimes | Sort-Object)
        $p1 = [ordered]@{}
        foreach ($metric in 'CPU_INDIRECT_AREAS', 'CPU_COMMAND_CHECKS', 'COMMAND_MISMATCHES',
                'CPU_COMMAND_BYTES', 'GPU_COMMAND_BYTES', 'TIME_BUDGET_STOPS', 'BYTE_BUDGET_STOPS',
                'FIRST_BUILDS', 'REBUILDS', 'RESORTS', 'PLAYER_UPDATES', 'STATIC_MESH_HITS',
                'STATIC_MESH_MISSES', 'STATIC_MESH_FALLBACKS', 'STATIC_MESH_BYTES') {
            $metricIndex = [Array]::IndexOf($timingData.metrics, $metric)
            if ($metricIndex -lt 0) { throw "Missing P1 metric $metric" }
            $total = 0L
            foreach ($frame in $timingData.frames) { $total += $frame.counts[$metricIndex] }
            $p1[$metric] = $total
        }
        if ($p1.COMMAND_MISMATCHES -ne 0) { throw 'Indirect command mismatch' }
        if ($CpuIndirect -and ($p1.CPU_INDIRECT_AREAS -eq 0 -or $p1.CPU_COMMAND_CHECKS -eq 0)) {
            throw 'CPU indirect experiment recorded no verified commands'
        }
        if ($StaticMeshes -and $ChestGrid -and $p1.STATIC_MESH_HITS -eq 0) { throw 'Chest grid recorded no mesh hits' }
        if ($QueueStress -and ($p1.FIRST_BUILDS -eq 0 -or $p1.PLAYER_UPDATES -eq 0)) {
            throw 'Queue stress missed first builds or player edits'
        }
        $result.p1Totals = $p1
        $result.graph = [ordered]@{
            traversals = $calls - $checks
            parityChecks = $checks
            requests = $totals
            oldestDeferredMs = $oldest / 1e6
            p95MsIncludingChecks = $sortedTimes[[Math]::Ceiling($Frames * 0.95) - 1]
        }
    }
    return $result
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
                "-PcpuIndirect=$($CpuIndirect.IsPresent)" "-PsectionScheduling=$($SectionScheduling.IsPresent)" `
                "-PstaticMeshes=$($StaticMeshes.IsPresent)" "-PchestGrid=$($ChestGrid.IsPresent)" "-PqueueStress=$($QueueStress.IsPresent)" `
                "-PgraphReuse=$($GraphReuse.IsPresent)" "-PgraphVerify=$($GraphVerify.IsPresent)" "-PgraphStress=$($GraphStress.IsPresent)" `
                "-PframeTiming=$measureTiming" "-PbaselineFrameQueue=$FrameQueueSize" "-PbaselinePresentMode=$($PresentMode.ToLowerInvariant())" `
                "-PsyncValidation=$($SyncValidation.IsPresent)" "-PbaselineDistance=$RenderDistance" "-PbaselineSweep=$($SweepCamera.IsPresent)" `
                "-PrendererExperiment=$RendererExperiment" "-PparticlesOnly=$($ParticlesOnly.IsPresent)" `
                "-PoverlayLifecycle=$($OverlayLifecycle.IsPresent)" runClient 2>&1 | Out-File -LiteralPath $log -Encoding UTF8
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
                if ($ParticlesOnly) { break }
            }
            $summaries += [ordered]@{ run = $stage; startup = $startup }
            continue
        }
        & "$PSScriptRoot/verify.ps1" -Root $directory -Backend $Backend -FrameLimit $FrameLimit -Frames $Frames -Jfr $($Jfr.IsPresent) -RenderDistance $RenderDistance
        if ($GpuChunkCulling -and !(Select-String -Path $log -Encoding UTF8 -SimpleMatch 'GPU_CHUNK_CULLING final state=ACTIVE' -Quiet)) { throw 'GPU culling failed verification' }
        $capture = Get-Content -Raw -Encoding UTF8 -LiteralPath "$directory/capture.json" | ConvertFrom-Json
        if ($Backend -eq 'vulkan') {
            if ($capture.frameQueueSize -ne $FrameQueueSize) { throw "Unexpected frame queue size $($capture.frameQueueSize)" }
            if ($PresentMode -ne 'auto' -and $capture.presentMode -ne $PresentMode) {
                throw "Requested $PresentMode but swapchain used $($capture.presentMode)"
            }
        }
        $summaries += [ordered]@{
            run = $stage
            frameQueueSize = if ($Backend -eq 'vulkan') { $capture.frameQueueSize }
            presentMode = if ($Backend -eq 'vulkan') { $capture.presentMode }
            frameTiming = if ($measureTiming) { Get-FrameTiming $directory $capture }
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
        particlesOnly = $ParticlesOnly.IsPresent
        overlayLifecycle = $OverlayLifecycle.IsPresent
        backend = $Backend
        frameLimit = $FrameLimit
        frames = $Frames
        jfr = $Jfr.IsPresent
        gpuChunkCulling = $GpuChunkCulling.IsPresent
        cpuIndirect = $CpuIndirect.IsPresent
        sectionScheduling = $SectionScheduling.IsPresent
        staticMeshes = $StaticMeshes.IsPresent
        chestGrid = $ChestGrid.IsPresent
        queueStress = $QueueStress.IsPresent
        graphReuse = $GraphReuse.IsPresent
        graphVerify = $GraphVerify.IsPresent
        graphStress = $GraphStress.IsPresent
        syncValidation = $SyncValidation.IsPresent
        terrainProfile = $TerrainProfile.IsPresent
        frameTiming = $measureTiming
        requestedPresentMode = $PresentMode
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
