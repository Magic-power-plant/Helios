param(
    [ValidatePattern('^[A-Za-z0-9_-]+$')]
    [string]$Run = (Get-Date -Format 'yyyyMMdd-HHmmss'),
    [string]$SnapshotRun = 'part1',
    [ValidateRange(1, 10)]
    [int]$Repeats = 3,
    [ValidateRange(1, 260)]
    [int]$FrameLimit = 240,
    [ValidateRange(1, 100000)]
    [int]$Frames = 0,
    [ValidateRange(320, 7680)]
    [int]$Width = 960,
    [ValidateRange(240, 4320)]
    [int]$Height = 540,
    [string]$GpuName = '',
    [ValidateRange(2, 32)]
    [int]$RenderDistance = 6,
    [switch]$SweepCamera,
    [switch]$ShowHud,
    [switch]$Jfr,
    [switch]$PresentMon,
    [string]$PresentMonPath = '',
    [switch]$GpuTiming,
    [switch]$PipelineStatistics
)
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
$utf8 = [System.Text.UTF8Encoding]::new($false)
[Console]::InputEncoding = $utf8
[Console]::OutputEncoding = $utf8
$OutputEncoding = $utf8
$repo = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
. (Join-Path $PSScriptRoot '../performance/presentmon.ps1')
$root = Join-Path $repo "run/embeddium-baseline/$Run"
if ($PipelineStatistics) { $GpuTiming = $true }
if ($Frames -eq 0) { $Frames = if ($Jfr) { 20000 } else { 720 } }
$embeddium = Join-Path $repo 'libs/embeddium-0.3.31+mc1.20.1.jar'
$expectedEmbeddiumSha256 = 'eed3d1325f2acc2fd4e69bb495e5ccb91d962126ac5330f0582ebc2a3daf47fb'

function Get-SaveManifest([string]$Directory) {
    Get-ChildItem -LiteralPath $Directory -File -Recurse | Sort-Object FullName | ForEach-Object {
        $relative = $_.FullName.Substring($Directory.Length + 1).Replace('\', '/')
        "$((Get-FileHash -LiteralPath $_.FullName -Algorithm SHA256).Hash)  $relative"
    }
}

function Get-Median([double[]]$Values) {
    $sorted = @($Values | Sort-Object)
    $middle = [Math]::Floor($sorted.Count / 2)
    if ($sorted.Count % 2 -eq 0) { return ($sorted[$middle - 1] + $sorted[$middle]) / 2 }
    return $sorted[$middle]
}

if (!(Test-Path -LiteralPath $embeddium)) { throw "Missing $embeddium" }
if ((Get-FileHash -LiteralPath $embeddium -Algorithm SHA256).Hash -ne $expectedEmbeddiumSha256) {
    throw 'Embeddium jar hash differs from the reviewed baseline input'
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
        $stage = "embeddium-$repeat"
        $directory = Join-Path $root $stage
        New-Item -ItemType Directory -Path $directory | Out-Null
        if ($snapshot) {
            New-Item -ItemType Directory -Path "$directory/saves" | Out-Null
            Copy-Item -LiteralPath $snapshot -Destination "$directory/saves/Baseline" -Recurse
            $sourceManifest | Set-Content -LiteralPath "$directory/save.sha256" -Encoding UTF8
        }

        $log = Join-Path $directory 'gradle.log'
        Write-Host "Running $stage ($log)"
        $previousErrorActionPreference = $ErrorActionPreference
        try {
            $ErrorActionPreference = 'Continue'
            $gradleArgs = @(
                '--offline', '-PglRedirectService=false', '-PwithCreate=false',
                '-I', 'tests/embeddium-baseline/probe.init.gradle',
                "-PembeddiumBaselineRun=$Run", "-PembeddiumBaselineRepeat=$repeat",
                "-PembeddiumBaselineFrameLimit=$FrameLimit", "-PembeddiumBaselineFrames=$Frames",
                "-PbaselineWidth=$Width", "-PbaselineHeight=$Height",
                "-PbaselineDistance=$RenderDistance", "-PbaselineSweep=$($SweepCamera.IsPresent)", "-PbaselineHud=$($ShowHud.IsPresent)",
                "-PembeddiumBaselineJfr=$($Jfr.IsPresent)", "-PembeddiumBaselineGpuTiming=$($GpuTiming.IsPresent)",
                "-PpipelineStatistics=$($PipelineStatistics.IsPresent)",
                'runEmbeddiumBaseline'
            )
            if ($PresentMon) {
                $exitCode = Invoke-GradleWithPresentMon -FilePath (Join-Path $repo 'gradlew.bat') `
                    -ArgumentList $gradleArgs -WorkingDirectory $repo -PidPath (Join-Path $directory 'presentmon.pid') `
                    -Directory $directory -RepoRoot $repo -SessionName "embeddium-$Run-$repeat" -PresentMonPath $PresentMonPath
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
        & "$PSScriptRoot/verify.ps1" -Root $directory -FrameLimit $FrameLimit -Frames $Frames -Jfr $($Jfr.IsPresent) -GpuTiming:$($GpuTiming.IsPresent) `
            -RenderDistance $RenderDistance -SweepCamera:$SweepCamera -ShowHud:$ShowHud -Width $Width -Height $Height -GpuName $GpuName
        $capture = Get-Content -Raw -Encoding UTF8 -LiteralPath "$directory/capture.json" | ConvertFrom-Json
        if ($PipelineStatistics -and ($capture.gpuTiming.vertexShaderInvocations -le 0 -or
            $capture.gpuTiming.fragmentShaderInvocations -le 0)) { throw 'Missing pipeline statistics' }
        $presentMonSummary = if ($PresentMon) {
            Get-Content -Raw -Encoding UTF8 -LiteralPath (Join-Path $directory 'presentmon-summary.json') | ConvertFrom-Json
        } else { $null }
        $summaries += [ordered]@{
            run = $stage
            summary = $capture.summary
            gpu = $capture.gpu
            driver = $capture.driver
            worldCamera = $capture.worldCamera
            entities = $capture.entities
            jfr = $(if ($Jfr) { $capture.jfr } else { $null })
            gpuTiming = $(if ($GpuTiming) { $capture.gpuTiming } else { $null })
            presentMon = $presentMonSummary
        }
    }

    if ($snapshot -and (Compare-Object $sourceManifest @(Get-SaveManifest $snapshot))) {
        throw "Source save changed during baseline run: $snapshot"
    }
    $aggregate = [ordered]@{}
    foreach ($metric in 'medianFrameMs', 'p95FrameMs', 'meanFrameMs', 'medianFps', 'meanAllocatedBytes') {
        $aggregate[$metric] = Get-Median @($summaries | ForEach-Object { [double]$_.summary.$metric })
    }
    $result = [ordered]@{
        revision = (git rev-parse HEAD)
        changes = @(git status --short -- build.gradle gradle/client-probes.gradle tests/embeddium-baseline tests/jfr)
        snapshotRun = $SnapshotRun
        repeats = $Repeats
        width = $Width
        height = $Height
        gpuName = $GpuName
        frameLimit = $FrameLimit
        renderDistance = $RenderDistance
        pipelineStatistics = $PipelineStatistics.IsPresent
        sweepCamera = $SweepCamera.IsPresent
        showHud = $ShowHud.IsPresent
        frames = $Frames
        jfr = $Jfr.IsPresent
        presentMon = $PresentMon.IsPresent
        gpuTiming = $GpuTiming.IsPresent
        embeddium = [ordered]@{
            version = '0.3.31+mc1.20.1'
            sha256 = $expectedEmbeddiumSha256
        }
        drivers = @(Get-CimInstance Win32_VideoController | Select-Object Name, DriverVersion)
        summary = $aggregate
        runs = $summaries
    }
    $result | ConvertTo-Json -Depth 10 | Set-Content -LiteralPath "$root/baseline.json" -Encoding UTF8
    Write-Host "Embeddium baseline evidence: $root/baseline.json"
} finally {
    Pop-Location
}
