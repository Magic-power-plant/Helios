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
    [switch]$PresentMon,
    [string]$PresentMonPath = '',
    [switch]$NoPerformanceProbe,
    [switch]$TerrainProfile,
    [switch]$PipelineStatistics,
    [switch]$BandedQuadCulling,
    [switch]$FrameTiming,
    [switch]$Offscreen,
    [switch]$FrameSyncStress,
    [ValidateSet(0, 2, 3, 4, 5)]
    [int]$FrameQueueSize = 2,
    [ValidateSet('auto', '4', '6')]
    [string]$SwapchainImages = 'auto',
    [ValidateSet('auto', 'immediate', 'mailbox', 'fifo')]
    [string]$PresentMode = 'auto',
    [switch]$GpuChunkCulling,
    [switch]$CpuIndirect,
    [switch]$CutoutVertexFog,
    [switch]$CutoutSharedFog,
    [switch]$MovingTerrainCache,
    [switch]$GraphProjection,
    [switch]$ExactTerrainView,
    [switch]$MoveCamera,
    [switch]$SectionScheduling,
    [switch]$AsyncSectionUploads,
    [switch]$StaticMeshes,
    [switch]$ChestGrid,
    [switch]$QueueStress,
    [switch]$GraphReuse,
    [switch]$GraphVerify,
    [switch]$GraphStress,
    [switch]$SyncValidation,
    [switch]$SweepCamera,
    [switch]$ShowHud,
    [switch]$OverlayLifecycle,
    [switch]$ParticlesOnly,
    [switch]$DynamicParticles,
    [switch]$SceneProfile,
    [switch]$ShaderOptimization,
    [ValidateSet('off', 'control', 'reuse', 'packed', 'candidate')]
    [string]$RendererExperiment = 'off',
    [ValidateRange(320, 7680)]
    [int]$Width = 960,
    [ValidateRange(240, 4320)]
    [int]$Height = 540,
    [ValidateRange(-1, 32)]
    [int]$Device = 0,
    [string]$GpuName = '',
    [ValidateRange(2, 32)]
    [int]$RenderDistance = 6,
    [switch]$SectionApplyBudget,
    [switch]$WorldSwitchStress
)
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
$utf8 = [System.Text.UTF8Encoding]::new($false)
[Console]::InputEncoding = $utf8
[Console]::OutputEncoding = $utf8
$OutputEncoding = $utf8
$repo = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
. (Join-Path $PSScriptRoot '../performance/presentmon.ps1')
$root = Join-Path $repo "run/helios-baseline/$Run"
if ($CpuIndirect -and $GpuChunkCulling) { throw 'Select one indirect command source' }
if ($CutoutVertexFog -and $CutoutSharedFog) { throw 'Select one cutout fog variant' }
if ($ShaderOptimization) { $SceneProfile = $true }
if ($SceneProfile) {
    if ($Backend -ne 'vulkan' -or $RendererExperiment -ne 'off' -or $Offscreen -or $OverlayLifecycle -or
            $FrameSyncStress -or $QueueStress -or $WorldSwitchStress -or $GraphStress -or $MoveCamera -or $SweepCamera) {
        throw 'Scene profiling requires a dedicated onscreen Vulkan run with a fixed camera'
    }
    $TerrainProfile = $true
}
if ($MoveCamera -and ($SweepCamera -or $QueueStress -or $WorldSwitchStress -or $GraphStress -or $RendererExperiment -ne 'off')) {
    throw 'Select one camera path per run'
}
if ($GraphVerify -and $SweepCamera) { $ExactTerrainView = $true }
if ($GraphProjection -or $ExactTerrainView -or $MovingTerrainCache -or $MoveCamera -or $CutoutSharedFog -or $BandedQuadCulling) {
    if ($Backend -ne 'vulkan') { throw 'Terrain movement experiments require Vulkan' }
    if (!$NoPerformanceProbe) { $TerrainProfile = $true }
}
if ($WorldSwitchStress) {
    if (!$SnapshotRun -or $Offscreen) { throw 'World switch stress requires a source save and an onscreen swapchain' }
    $QueueStress = $FrameSyncStress = $true
}
$budgetEnabled = $SectionScheduling -or $SectionApplyBudget
if ($PipelineStatistics -or $CpuIndirect -or $CutoutVertexFog -or $StaticMeshes -or $ChestGrid -or $QueueStress) {
    if ($Backend -ne 'vulkan') { throw 'P1 experiments require Vulkan' }
    $TerrainProfile = $true
}
if ($budgetEnabled -or $AsyncSectionUploads) {
    if ($Backend -ne 'vulkan') { throw 'P1 experiments require Vulkan' }
    if (!$NoPerformanceProbe) { $TerrainProfile = $true }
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
if ($FrameSyncStress) {
    if ($Frames -gt 0 -and $Frames -lt 120) { throw 'Frame sync stress needs at least 120 frames' }
    $OverlayLifecycle = $FrameTiming = $true
}
if ($OverlayLifecycle) {
    if ($Backend -ne 'vulkan') { throw 'Overlay lifecycle verification requires Vulkan' }
    $SyncValidation = $true
}
if ($DynamicParticles) { $ParticlesOnly = $true }
if ($ParticlesOnly -and $RendererExperiment -eq 'off') { throw 'Select a renderer experiment for -ParticlesOnly' }
if ($RendererExperiment -ne 'off') {
    if ($Backend -ne 'vulkan' -or $SweepCamera -or $GpuChunkCulling -or $RenderDistance -lt 4) {
        throw 'Renderer experiments require Vulkan, fixed camera, CPU culling and visible clouds'
    }
    $TerrainProfile = $Jfr = $true
    if (!$DynamicParticles) { $SyncValidation = $true }
    if ($Frames -eq 0) { $Frames = 720 }
}
if ($NoPerformanceProbe -and ($FrameTiming -or $TerrainProfile -or $PresentMode -ne 'auto' -or $Offscreen)) {
    throw 'NoPerformanceProbe cannot be combined with explicit PerformanceProbe timing options'
}
if ($Backend -eq 'vulkan' -and !$Jfr -and !$NoPerformanceProbe -and !$FrameTiming -and !$TerrainProfile -and
    $PresentMode -eq 'auto' -and !$Offscreen -and !$OverlayLifecycle) {
    $FrameTiming = $true
}
if ($Frames -eq 0) { $Frames = if ($Jfr) { 20000 } else { 720 } }
if ($Offscreen -and ($PresentMode -ne 'auto' -or $SwapchainImages -ne 'auto')) {
    throw 'Offscreen controls have no presentation mode or swapchain image policy'
}
if ($PresentMon -and $Offscreen) { throw 'PresentMon requires onscreen presentation' }
$measureTiming = $FrameTiming -or $TerrainProfile -or $PresentMode -ne 'auto' -or $Offscreen
$imageCount = if ($SwapchainImages -eq 'auto') { 0 } else { [int]$SwapchainImages }
if ($Backend -ne 'vulkan' -and ($measureTiming -or $PSBoundParameters.ContainsKey('FrameQueueSize') -or $PSBoundParameters.ContainsKey('SwapchainImages'))) {
    throw 'Frame timing, present mode and frame queue experiments require Vulkan'
}

function Get-SaveManifest([string]$Directory) {
    Get-ChildItem -LiteralPath $Directory -File -Recurse | Sort-Object FullName | ForEach-Object {
        $relative = $_.FullName.Substring($Directory.Length + 1).Replace('\','/')
        "$((Get-FileHash -LiteralPath $_.FullName -Algorithm SHA256).Hash)  $relative"
    }
}

function Get-Median([double[]]$Values) {
    return Get-SortedMedian @($Values | Sort-Object)
}

function Get-SortedMedian([double[]]$Values) {
    $middle = [Math]::Floor($Values.Count / 2)
    if ($Values.Count % 2 -eq 0) { return ($Values[$middle - 1] + $Values[$middle]) / 2 }
    return $Values[$middle]
}

function Get-CpuProfile($Timing) {
    if (!$Timing.detailed) { throw 'CPU section profiling requires detailed PerformanceProbe data' }
    $samples = $Timing.frames
    $count = $samples.Count
    foreach ($frame in $samples) {
        if ($frame.cpuWallNs -le 0 -or $frame.cpuCalls.Count -ne $Timing.cpuSections.Count -or
            $frame.cpuNs.Count -ne $Timing.cpuSections.Count -or $frame.cpuExclusiveNs.Count -ne $Timing.cpuSections.Count) {
            throw "Invalid CPU profile at frame $($frame.index)"
        }
    }

    # intervalNs ends at the start of this frame. Use the same frame's rendering window for attribution.
    $slowCount = [int][Math]::Ceiling($count * 0.05)
    $slowFrames = @($samples | Sort-Object -Property @{ Expression = 'cpuWallNs'; Descending = $true }, index |
        Select-Object -First $slowCount)
    $sections = [ordered]@{}
    foreach ($section in 'COMMAND_DRAW', 'COMMAND_PIPELINE', 'DESCRIPTOR_BIND', 'COMMAND_BARRIER',
            'SECTION_APPLY', 'TERRAIN_SETUP', 'FRAME_FENCE_WAIT', 'SECTION_GRAPH',
            'FRAME_ACQUIRE', 'FRAME_SUBMIT', 'FRAME_PRESENT') {
        $index = [Array]::IndexOf($Timing.cpuSections, $section)
        if ($index -lt 0) { throw "Missing CPU section $section" }
        $calls = $exclusive = $slowExclusive = 0L
        [double[]]$times = foreach ($frame in $samples) {
            $elapsed = $frame.cpuNs[$index]
            $own = $frame.cpuExclusiveNs[$index]
            $hits = $frame.cpuCalls[$index]
            if ($own -lt 0 -or $own -gt $elapsed -or $hits -lt 0 -or ($hits -eq 0 -and $elapsed -ne 0)) {
                throw "Invalid $section at frame $($frame.index)"
            }
            $calls += $hits
            $exclusive += $own
            $elapsed / 1e6
        }
        foreach ($frame in $slowFrames) { $slowExclusive += $frame.cpuExclusiveNs[$index] }
        [Array]::Sort($times)
        $sections[$section] = [ordered]@{
            callsPerFrame = $calls / $count
            medianMs = Get-SortedMedian $times
            p95Ms = $times[[Math]::Ceiling($count * 0.95) - 1]
            p99Ms = $times[[Math]::Ceiling($count * 0.99) - 1]
            meanExclusiveMs = $exclusive / $count / 1e6
            slowMeanExclusiveMs = $slowExclusive / $slowCount / 1e6
        }
    }
    return [ordered]@{
        slowFrameCount = $slowCount
        slowMinWallMs = $slowFrames[-1].cpuWallNs / 1e6
        sections = $sections
    }
}

function Get-FrameTiming([string]$Directory, $Capture) {
    $timingData = Get-Content -Raw -Encoding UTF8 -LiteralPath "$Directory/terrain_performance.json" | ConvertFrom-Json
    if ($timingData.frames.Count -ne $Frames -or $timingData.frameQueueSize -ne $Capture.frameQueueSize -or
        $timingData.swapchainImages -ne $Capture.swapchainImages -or
        $timingData.requestedSwapchainImages -ne $Capture.requestedSwapchainImages -or
        $timingData.colorImages -ne $Capture.colorImages -or
        $timingData.presentMode -ne $Capture.presentMode) { throw 'Inconsistent frame timing profile' }

    $medians = [ordered]@{}
    $p95 = [ordered]@{}
    foreach ($section in 'FRAME_FENCE_WAIT', 'FRAME_ACQUIRE', 'FRAME_SUBMIT', 'FRAME_PRESENT') {
        $index = [Array]::IndexOf($timingData.cpuSections, $section)
        if ($index -lt 0) { throw "Missing CPU section $section" }
        $times = foreach ($frame in $timingData.frames) {
            $expected = 1
            if ($Offscreen -and $section -in 'FRAME_ACQUIRE','FRAME_PRESENT') { $expected = 0 }
            if ($section -eq 'FRAME_SUBMIT' -and $frame.segmented) { $expected += $frame.flushes.Count }
            if ($frame.cpuCalls[$index] -ne $expected -or $frame.cpuNs[$index] -lt 0) {
                throw "Invalid $section at frame $($frame.index)"
            }
            $frame.cpuNs[$index] / 1e6
        }
        $medians[$section] = Get-Median $times
        $p95[$section] = @($times | Sort-Object)[[Math]::Ceiling($Frames * 0.95) - 1]
    }
    $fence = [Array]::IndexOf($timingData.cpuSections, 'FRAME_FENCE_WAIT')
    $acquire = [Array]::IndexOf($timingData.cpuSections, 'FRAME_ACQUIRE')
    $lastSubmission = @{}
    $imageUses = [long[]]::new($Capture.colorImages)
    $previousSerial = 0L
    $waits = foreach ($frame in $timingData.frames) {
        $slot = $frame.frameSlot
        if ($slot -lt 0 -or $slot -ge $Capture.frameQueueSize -or $frame.imageIndex -lt 0 -or
            $frame.imageIndex -ge $Capture.colorImages -or $frame.submissionSerial -le $previousSerial -or
            $frame.submitStartNs -lt $frame.start -or $frame.submitEndNs -lt $frame.submitStartNs) {
            throw "Invalid submission at frame $($frame.index)"
        }
        if ($frame.retiredSubmissionSerial -ne 0 -and $lastSubmission.ContainsKey($slot) -and
                $frame.retiredSubmissionSerial -ne $lastSubmission[$slot]) {
            throw "Retired submission does not match slot $slot at frame $($frame.index)"
        }
        $lastSubmission[$slot] = $frame.submissionSerial
        $imageUses[$frame.imageIndex]++
        $previousSerial = $frame.submissionSerial
        $first = if ($frame.segmented) { $frame.flushes[0] } else { $frame }
        if ($first.acquireWait -eq $Offscreen.IsPresent -or ($first.acquireWait -and $first.waitSemaphoreCount -lt 1) -or
            ($frame.segmented -and ($frame.acquireWait -or @($frame.flushes | Select-Object -Skip 1 | Where-Object acquireWait).Count))) {
            throw "Invalid acquire semaphore ownership at frame $($frame.index)"
        }
        ($frame.cpuNs[$fence] + $frame.cpuNs[$acquire]) / 1e6
    }
    $medians['fencePlusAcquire'] = Get-Median $waits
    $p95['fencePlusAcquire'] = @($waits | Sort-Object)[[Math]::Ceiling($Frames * 0.95) - 1]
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
            $p95[$label] = @($times | Sort-Object)[[Math]::Ceiling($Frames * 0.95) - 1]
        }
        if ($Frames -gt 1) {
            $intervals = @($timingData.frames | Select-Object -Skip 1 -ExpandProperty gpuGapMs | Sort-Object)
            if ($intervals.Count -ne $Frames - 1) { throw 'Incomplete GPU gap series' }
            $medians['gpuGap'] = Get-Median $intervals
            $p95['gpuGap'] = $intervals[[Math]::Ceiling($intervals.Count * 0.95) - 1]
        }
        $gaps = foreach ($frame in $timingData.frames) {
            $full = [Array]::IndexOf($frame.labels, 'full_frame')
            $main = [Array]::IndexOf($frame.labels, 'main_pass')
            $frame.gpuMs[$full] - $frame.gpuMs[$main]
        }
        $medians['fullMinusMain'] = Get-Median $gaps
    }
    $result = [ordered]@{ timestampCapability = $timingData.timestampCapability; medianMs = $medians; p95Ms = $p95 }
    $result.longGpuGaps = $timingData.gpuGapWindows.Count
    $result.imageUses = $imageUses
    if ($FrameSyncStress -and !($timingData.frames | Where-Object segmented | Select-Object -First 1)) {
        throw 'Frame sync stress did not split a submission'
    }
    if ($TerrainProfile) {
        $result.cpuProfile = Get-CpuProfile $timingData
        $passTotals = [ordered]@{}
        foreach ($metric in 'PASS_BEGIN', 'PASS_END', 'MAIN_CLEAR_COMMANDS', 'OFFSCREEN_CLEAR_COMMANDS',
                'TARGET_CLEARS_REUSED', 'IMAGE_READBACKS', 'FLUSHES', 'DESCRIPTOR_BINDS',
                'DESCRIPTOR_BINDS_SKIPPED', 'DESCRIPTOR_WRITES', 'UNIFORM_UPLOADS', 'UNIFORM_UPLOADS_SKIPPED',
                'ASYNC_SECTION_BATCHES', 'CPU_COMMAND_BYTES', 'CPU_COMMAND_MAPPED_BYTES',
                'CPU_COMMAND_REUSED_BYTES', 'CPU_COMMAND_CACHE_HITS') {
            $metricIndex = [Array]::IndexOf($timingData.metrics, $metric)
            if ($metricIndex -lt 0) { throw "Missing pass metric $metric" }
            $total = 0L
            foreach ($frame in $timingData.frames) { $total += $frame.counts[$metricIndex] }
            $passTotals[$metric] = $total
        }
        $result.passTotals = $passTotals
        if ($passTotals.CPU_COMMAND_MAPPED_BYTES + $passTotals.CPU_COMMAND_REUSED_BYTES -gt $passTotals.CPU_COMMAND_BYTES) {
            throw 'Mapped and reused bytes exceed submitted CPU indirect commands'
        }
        if ($PipelineStatistics) {
            $statistics = [ordered]@{ capability = $timingData.pipelineStatisticsCapability }
            $samples = @($timingData.frames | Where-Object { $_.PSObject.Properties['cutoutMipped'] } | ForEach-Object { $_.cutoutMipped })
            $statistics.frames = $samples.Count
            if ($statistics.capability -eq 'available' -and !$samples.Count) { throw 'No CUTOUT_MIPPED statistics collected' }
            if ($samples.Count) {
                foreach ($field in 'inputAssemblyPrimitives', 'vertexShaderInvocations', 'fragmentShaderInvocations', 'pixels', 'overdraw') {
                    $statistics[$field] = Get-Median ($samples | ForEach-Object { $_.$field })
                }
            }
            $result.cutoutMippedMedian = $statistics
        }
        if ($AsyncSectionUploads -and $QueueStress -and $passTotals.ASYNC_SECTION_BATCHES -eq 0) {
            throw 'Queue stress recorded no asynchronous section uploads'
        }
        $asyncIndex = [Array]::IndexOf($timingData.metrics, 'ASYNC_SECTION_BATCHES')
        $applyIndex = [Array]::IndexOf($timingData.cpuSections, 'SECTION_APPLY')
        $bytesIndex = [Array]::IndexOf($timingData.metrics, 'RESULT_BYTES')
        $appliedIndex = [Array]::IndexOf($timingData.metrics, 'RESULTS_APPLIED')
        if ($bytesIndex -lt 0 -or $appliedIndex -lt 0) { throw 'Missing section result counters' }
        foreach ($frame in $timingData.frames) {
            $batches = $frame.counts[$asyncIndex]
            if ($batches -gt 0) {
                $first = if ($frame.segmented) { $frame.flushes[0] } else { $frame }
                if (!$AsyncSectionUploads -or $first.waitSemaphoreCount -lt ($batches + [int]$first.acquireWait)) {
                    throw "Missing asynchronous upload waits or unexpected batch at frame $($frame.index)"
                }
            }
            # The first result of each application pass may exceed the byte budget.
            if ($budgetEnabled -and $frame.cpuCalls[$applyIndex] -eq 1 -and $frame.counts[$appliedIndex] -gt 1 -and
                $frame.counts[$bytesIndex] -gt $Capture.sectionBudgetBytes) {
                throw "Section byte budget exceeded at frame $($frame.index)"
            }
        }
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
        if ($MoveCamera -and $Frames -ge 720 -and ($totals.TRANSLATION -lt $Frames * 0.95 -or $totals.CAMERA_SECTION -eq 0)) {
            throw 'Camera translation was not exercised throughout the sample'
        }
        $sortedTimes = @($graphTimes | Sort-Object)
        $p1 = [ordered]@{}
        foreach ($metric in 'CPU_INDIRECT_AREAS', 'CPU_COMMAND_CHECKS', 'COMMAND_MISMATCHES',
                'GRAPH_VIEW_CHECKS', 'GRAPH_REUSED_SECTIONS', 'GRAPH_REUSED_VIEWS',
                'GRAPH_BOUNDARY_HITS', 'GRAPH_BOUNDARY_SKIPPED',
                'CPU_COMMAND_BYTES', 'GPU_COMMAND_BYTES', 'TIME_BUDGET_STOPS', 'BYTE_BUDGET_STOPS',
                'RESULTS_APPLIED', 'RESULTS_DROPPED', 'RESULT_BYTES', 'QUEUE_THROTTLED', 'NEAR_UNCOMPILED', 'PLAYER_UPDATE_NS',
                'FIRST_BUILDS', 'REBUILDS', 'RESORTS', 'PLAYER_UPDATES', 'STATIC_MESH_HITS',
                'STATIC_MESH_MISSES', 'STATIC_MESH_FALLBACKS', 'STATIC_MESH_BYTES') {
            $metricIndex = [Array]::IndexOf($timingData.metrics, $metric)
            if ($metricIndex -lt 0) { throw "Missing P1 metric $metric" }
            $total = 0L
            foreach ($frame in $timingData.frames) { $total += $frame.counts[$metricIndex] }
            $p1[$metric] = $total
        }
        if ($p1.COMMAND_MISMATCHES -ne 0) { throw 'Indirect command mismatch' }
        if ($GraphProjection -and $GraphVerify -and !$GpuChunkCulling -and ($MoveCamera -or $SweepCamera) -and $p1.GRAPH_VIEW_CHECKS -eq 0) {
            throw 'No camera-only graph update was compared'
        }
        if ($CpuIndirect -and ($p1.CPU_INDIRECT_AREAS -eq 0 -or $p1.CPU_COMMAND_CHECKS -eq 0)) {
            throw 'CPU indirect experiment recorded no verified commands'
        }
        if ($StaticMeshes -and $ChestGrid -and $p1.STATIC_MESH_HITS -eq 0) { throw 'Chest grid recorded no mesh hits' }
        if ($QueueStress -and ($p1.FIRST_BUILDS -eq 0 -or $p1.PLAYER_UPDATES -eq 0)) {
            throw 'Queue stress missed first builds or player edits'
        }
        $result.p1Totals = $p1
        $backlog = [ordered]@{}
        foreach ($metric in 'BACKLOG_SIZE', 'BACKLOG_BYTES', 'OLDEST_RESULT_NS') {
            $metricIndex = [Array]::IndexOf($timingData.metrics, $metric)
            if ($metricIndex -lt 0) { throw "Missing section backlog metric $metric" }
            $peak = 0L
            foreach ($frame in $timingData.frames) {
                $peak = [Math]::Max($peak, [long]$frame.counts[$metricIndex])
            }
            $backlog[$metric] = [ordered]@{ peak = $peak; last = $timingData.frames[-1].counts[$metricIndex] }
        }
        $result.sectionBacklog = $backlog
        $result.graph = [ordered]@{
            traversals = $calls - $checks - $p1.GRAPH_REUSED_VIEWS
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
            if ($WorldSwitchStress) {
                Copy-Item -LiteralPath $snapshot -Destination "$directory/saves/BaselineSecond" -Recurse
            }
            $sourceManifest | Set-Content -LiteralPath "$directory/save.sha256" -Encoding UTF8
        }

        $log = Join-Path $directory 'gradle.log'
        Write-Host "Running $stage ($log)"
        $exitCode = 0
        $previousErrorActionPreference = $ErrorActionPreference
        try {
            $ErrorActionPreference = 'Continue'
            $gradleArgs = @(
                '--offline', '-PwithCreate=false',
                '-I', 'tests/helios-baseline/probe.init.gradle',
                "-PheliosBaselineRun=$Run", "-PheliosBaselineRepeat=$repeat",
                "-PheliosBaselineBackend=$Backend", "-PheliosBaselineFrameLimit=$FrameLimit",
                "-PheliosBaselineFrames=$Frames", "-PheliosBaselineJfr=$($Jfr.IsPresent)",
                "-PheliosBaselineWidth=$Width", "-PheliosBaselineHeight=$Height", "-PheliosBaselineDevice=$Device",
                "-PterrainProfile=$($TerrainProfile.IsPresent)", "-PgpuChunkCulling=$($GpuChunkCulling.IsPresent)",
                "-PpipelineStatistics=$($PipelineStatistics.IsPresent)",
                "-PbandedQuadCulling=$($BandedQuadCulling.IsPresent)",
                "-PcpuIndirect=$($CpuIndirect.IsPresent)", "-PsectionScheduling=$($SectionScheduling.IsPresent)",
                "-PcutoutVertexFog=$($CutoutVertexFog.IsPresent)",
                "-PcutoutSharedFog=$($CutoutSharedFog.IsPresent)",
                "-PgraphProjection=$($GraphProjection.IsPresent)", "-PmovingTerrainCache=$($MovingTerrainCache.IsPresent)",
                "-PexactTerrainView=$($ExactTerrainView.IsPresent)",
                "-PbaselineMove=$($MoveCamera.IsPresent)",
                "-PbaselineHud=$($ShowHud.IsPresent)",
                "-PsectionApplyBudget=$($SectionApplyBudget.IsPresent)",
                "-PasyncSectionUploads=$($AsyncSectionUploads.IsPresent)",
                "-PstaticMeshes=$($StaticMeshes.IsPresent)", "-PchestGrid=$($ChestGrid.IsPresent)", "-PqueueStress=$($QueueStress.IsPresent)",
                "-PgraphReuse=$($GraphReuse.IsPresent)", "-PgraphVerify=$($GraphVerify.IsPresent)", "-PgraphStress=$($GraphStress.IsPresent)",
                "-PframeTiming=$measureTiming", "-PbaselineFrameQueue=$FrameQueueSize", "-PbaselinePresentMode=$($PresentMode.ToLowerInvariant())",
                "-PbaselineSwapchainImages=$imageCount", "-PbaselineOffscreen=$($Offscreen.IsPresent)",
                "-PframeSyncStress=$($FrameSyncStress.IsPresent)",
                "-PworldSwitchStress=$($WorldSwitchStress.IsPresent)",
                "-PsyncValidation=$($SyncValidation.IsPresent)", "-PbaselineDistance=$RenderDistance", "-PbaselineSweep=$($SweepCamera.IsPresent)",
                "-PrendererExperiment=$RendererExperiment", "-PparticlesOnly=$($ParticlesOnly.IsPresent)",
                "-PdynamicParticles=$($DynamicParticles.IsPresent)",
                "-PsceneProfile=$($SceneProfile.IsPresent)", "-PshaderOptimization=$($ShaderOptimization.IsPresent)",
                "-PoverlayLifecycle=$($OverlayLifecycle.IsPresent)", 'runClient'
            )
            if ($PresentMon) {
                $exitCode = Invoke-GradleWithPresentMon -FilePath (Join-Path $repo 'gradlew.bat') `
                    -ArgumentList $gradleArgs -WorkingDirectory $repo -PidPath (Join-Path $directory 'presentmon.pid') `
                    -Directory $directory -RepoRoot $repo -SessionName "helios-$Run-$repeat" -PresentMonPath $PresentMonPath
            } else {
                & .\gradlew.bat @gradleArgs 2>&1 | Out-File -LiteralPath $log -Encoding UTF8
                $exitCode = $LASTEXITCODE
            }
        } finally {
            $ErrorActionPreference = $previousErrorActionPreference
        }
        if ($exitCode -ne 0) {
            Get-Content -LiteralPath $log -Encoding UTF8 -Tail 40
            throw "Gradle failed in $stage ($exitCode)"
        }
        if ($SceneProfile) {
            $scenes = Get-Content -Raw -Encoding UTF8 -LiteralPath "$directory/scenes.json" | ConvertFrom-Json
            $reloadRequests = $scenes.afterReload.compiled + $scenes.afterReload.hits - $scenes.beforeReload.compiled - $scenes.beforeReload.hits
            if ($scenes.shaderOptimization -ne $ShaderOptimization.IsPresent -or $scenes.title.shaderNs -le 0 -or
                    $reloadRequests -le 0 -or !(Test-Path -LiteralPath "$directory/hud.png") -or
                    !(Test-Path -LiteralPath "$directory/inventory.png") -or
                    $scenes.world.pipelineNs -le 0 -or $scenes.passBeginNs -le 0 -or $scenes.passEndNs -le 0 -or
                    $scenes.hud.Count -ne 360 -or $scenes.inventory.Count -ne 360 -or
                    ($scenes.hud.batches | Measure-Object -Sum).Sum -eq 0 -or
                    ($scenes.inventory.batches | Measure-Object -Sum).Sum -eq 0) {
                throw 'Incomplete scene profile'
            }
        }
        if ($OverlayLifecycle) {
            foreach ($name in 'hud','resized','reloaded') {
                if (!(Test-Path -LiteralPath "$directory/$name.png")) { throw "Missing overlay checkpoint $name" }
            }
        }
        if ($SyncValidation -and !(Select-String -Path $log -Encoding UTF8 -Pattern 'VULKANMOD_VALIDATION_FINAL warnings=[0-9]+ errors=0 ' -Quiet)) { throw 'Validation did not finish cleanly' }
        if (($WorldSwitchStress -or $SceneProfile -or $DynamicParticles -or ($AsyncSectionUploads -and $QueueStress)) -and
                !(Select-String -Path $log -Encoding UTF8 -Pattern 'VULKANMOD_FINAL_VMA_CENSUS buffers=0 images=0\b' -Quiet)) {
            throw 'Baseline did not retire all buffers and images'
        }
        if ($RendererExperiment -ne 'off') {
            $startup = Get-Content -Raw -Encoding UTF8 -LiteralPath "$directory/startup.json" | ConvertFrom-Json
            foreach ($scene in 'PARTICLES','ITEMS','CHESTS','WEATHER','CLOUDS') {
                & "$PSScriptRoot/verify.ps1" -Root "$directory/$scene" -Backend $Backend -FrameLimit $FrameLimit -Frames $Frames -Jfr True -RenderDistance $RenderDistance -Scene $scene -Width $Width -Height $Height -GpuName $GpuName
                if (!(Test-Path -LiteralPath "$directory/${scene}_performance.json")) { throw "Missing profile for $scene" }
                if ($ParticlesOnly) { break }
            }
            $summaries += [ordered]@{ run = $stage; startup = $startup }
            continue
        }
        & "$PSScriptRoot/verify.ps1" -Root $directory -Backend $Backend -FrameLimit $FrameLimit -Frames $Frames -Jfr $($Jfr.IsPresent) -RenderDistance $RenderDistance -Width $Width -Height $Height -GpuName $GpuName
        if ($GpuChunkCulling -and !(Select-String -Path $log -Encoding UTF8 -SimpleMatch 'GPU_CHUNK_CULLING final state=ACTIVE' -Quiet)) { throw 'GPU culling failed verification' }
        $capture = Get-Content -Raw -Encoding UTF8 -LiteralPath "$directory/capture.json" | ConvertFrom-Json
        if ($capture.sweepCamera -ne $SweepCamera.IsPresent -or $capture.showHud -ne $ShowHud.IsPresent) {
            throw 'Unexpected camera or HUD state'
        }
        if ($MoveCamera -and ($capture.worldCamera[1] -ne 0 -or $capture.worldCamera[2] -ne 30)) {
            throw 'Translation camera rotated during capture'
        }
        if ($capture.cutoutVertexFog -ne $CutoutVertexFog.IsPresent -or $capture.cutoutSharedFog -ne $CutoutSharedFog.IsPresent -or
            $capture.graphProjection -ne $GraphProjection.IsPresent -or $capture.exactTerrainView -ne $ExactTerrainView.IsPresent -or
            $capture.movingTerrainCache -ne $MovingTerrainCache.IsPresent -or $capture.moveCamera -ne $MoveCamera.IsPresent) {
            throw 'Unexpected terrain experiment configuration'
        }
        if ($WorldSwitchStress) {
            if (!$capture.syncValidation -or !$capture.netherRoundTrip -or $capture.rebuiltGeneration -le $capture.readbackGeneration) {
                throw 'Incomplete world switch stress capture'
            }
            foreach ($name in 'readback','switched') {
                if ((Get-Item -LiteralPath "$directory/$name.png").Length -eq 0) { throw "Empty checkpoint $name" }
            }
        }
        $presentMonSummary = if ($PresentMon) {
            Get-Content -Raw -Encoding UTF8 -LiteralPath (Join-Path $directory 'presentmon-summary.json') | ConvertFrom-Json
        } else { $null }
        if ($Backend -eq 'vulkan') {
            if (($FrameQueueSize -eq 0 -and $capture.frameQueueSize -notin 2, 3) -or
                ($FrameQueueSize -ne 0 -and $capture.frameQueueSize -ne $FrameQueueSize)) {
                throw "Unexpected frame queue size $($capture.frameQueueSize)"
            }
            if ($capture.sectionScheduling -ne $SectionScheduling.IsPresent -or
                $capture.asyncSectionUploads -ne $AsyncSectionUploads.IsPresent -or
                ($capture.sectionBudgetNs -gt 0) -ne $budgetEnabled -or ($capture.sectionBudgetBytes -gt 0) -ne $budgetEnabled) {
                throw 'Unexpected section scheduling, application budget or upload mode'
            }
            if ($Offscreen) {
                if ($capture.presentMode -ne 'offscreen' -or $capture.swapchainImages -ne 0 -or
                        $capture.colorImages -ne $capture.frameQueueSize) { throw 'Expected a private color target per frame slot' }
            } elseif ($capture.requestedSwapchainImages -lt 1 -or $capture.swapchainImages -lt $capture.requestedSwapchainImages -or
                    $capture.requestedSwapchainImages -lt $imageCount) {
                throw "Swapchain experiment unavailable: requested $($capture.requestedSwapchainImages), actual $($capture.swapchainImages)"
            }
            if ($PresentMode -ne 'auto' -and $capture.presentMode -ne $PresentMode) {
                throw "Requested $PresentMode but swapchain used $($capture.presentMode)"
            }
        }
        $summaries += [ordered]@{
            run = $stage
            frameQueueSize = if ($Backend -eq 'vulkan') { $capture.frameQueueSize }
            sectionBudgetNs = if ($Backend -eq 'vulkan') { $capture.sectionBudgetNs }
            sectionBudgetBytes = if ($Backend -eq 'vulkan') { $capture.sectionBudgetBytes }
            requestedSwapchainImages = if ($Backend -eq 'vulkan') { $capture.requestedSwapchainImages }
            swapchainImages = if ($Backend -eq 'vulkan') { $capture.swapchainImages }
            colorFormat = if ($Backend -eq 'vulkan') { $capture.colorFormat }
            depthFormat = if ($Backend -eq 'vulkan') { $capture.depthFormat }
            presentMode = if ($Backend -eq 'vulkan') { $capture.presentMode }
            frameTiming = if ($measureTiming) { Get-FrameTiming $directory $capture }
            summary = $capture.summary
            gpu = $capture.gpu
            driver = $capture.driver
            worldCamera = $capture.worldCamera
            entities = $capture.entities
            jfr = if ($Jfr) { $capture.jfr } else { $null }
            presentMon = $presentMonSummary
        }
    }

    if ($snapshot -and (Compare-Object $sourceManifest @(Get-SaveManifest $snapshot))) {
        throw "Source save changed during baseline run: $snapshot"
    }
    $aggregate = [ordered]@{}
    if ($RendererExperiment -eq 'off') {
        foreach ($metric in 'medianFrameMs', 'p95FrameMs', 'p99FrameMs', 'meanFrameMs', 'medianFps', 'meanAllocatedBytes') {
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
        dynamicParticles = $DynamicParticles.IsPresent
        sceneProfile = $SceneProfile.IsPresent
        shaderOptimization = $ShaderOptimization.IsPresent
        overlayLifecycle = $OverlayLifecycle.IsPresent
        backend = $Backend
        width = $Width
        height = $Height
        gpuDevice = if ($Backend -eq 'vulkan') { $Device } else { $null }
        gpuName = $GpuName
        frameLimit = $FrameLimit
        frames = $Frames
        jfr = $Jfr.IsPresent
        presentMon = $PresentMon.IsPresent
        performanceProbe = ($Backend -eq 'vulkan' -and $measureTiming)
        gpuChunkCulling = $GpuChunkCulling.IsPresent
        cpuIndirect = $CpuIndirect.IsPresent
        cutoutVertexFog = $CutoutVertexFog.IsPresent
        cutoutSharedFog = $CutoutSharedFog.IsPresent
        graphProjection = $GraphProjection.IsPresent
        exactTerrainView = $ExactTerrainView.IsPresent
        movingTerrainCache = $MovingTerrainCache.IsPresent
        moveCamera = $MoveCamera.IsPresent
        sectionScheduling = $SectionScheduling.IsPresent
        sectionApplyBudget = $budgetEnabled
        asyncSectionUploads = $AsyncSectionUploads.IsPresent
        staticMeshes = $StaticMeshes.IsPresent
        chestGrid = $ChestGrid.IsPresent
        queueStress = $QueueStress.IsPresent
        graphReuse = $GraphReuse.IsPresent
        graphVerify = $GraphVerify.IsPresent
        graphStress = $GraphStress.IsPresent
        syncValidation = $SyncValidation.IsPresent
        terrainProfile = $TerrainProfile.IsPresent
        pipelineStatistics = $PipelineStatistics.IsPresent
        bandedQuadCulling = $BandedQuadCulling.IsPresent
        frameTiming = $measureTiming
        offscreen = $Offscreen.IsPresent
        frameSyncStress = $FrameSyncStress.IsPresent
        worldSwitchStress = $WorldSwitchStress.IsPresent
        requestedPresentMode = $PresentMode
        swapchainImagePolicy = $SwapchainImages
        renderDistance = $RenderDistance
        sweepCamera = $SweepCamera.IsPresent
        showHud = $ShowHud.IsPresent
        drivers = @(Get-CimInstance Win32_VideoController | Select-Object Name,DriverVersion)
        summary = $aggregate
        runs = $summaries
    }
    $result | ConvertTo-Json -Depth 10 | Set-Content -LiteralPath "$root/baseline.json" -Encoding UTF8
    Write-Host "Helios baseline evidence: $root/baseline.json"
} finally {
    Pop-Location
}
