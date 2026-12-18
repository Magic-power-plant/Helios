Set-StrictMode -Version Latest

function Resolve-PresentMon {
    param(
        [string]$ExplicitPath = '',
        [Parameter(Mandatory)][string]$RepoRoot
    )

    $candidates = @()
    if ($ExplicitPath) { $candidates += $ExplicitPath }
    if ($env:PRESENTMON_PATH) { $candidates += $env:PRESENTMON_PATH }
    $candidates += @(
        (Join-Path $RepoRoot 'tools/presentmon/PresentMon.exe'),
        (Join-Path $RepoRoot 'tools/PresentMon/PresentMon.exe')
    )
    foreach ($candidate in $candidates) {
        if (Test-Path -LiteralPath $candidate -PathType Leaf) { return (Resolve-Path -LiteralPath $candidate).Path }
    }
    $command = Get-Command PresentMon.exe -ErrorAction SilentlyContinue
    if ($command) { return $command.Source }
    throw 'PresentMon.exe not found. Install it under tools/presentmon or set PRESENTMON_PATH.'
}

function Wait-PresentMonPid {
    param(
        [Parameter(Mandatory)][string]$PidPath,
        [Parameter(Mandatory)][System.Diagnostics.Process]$GradleProcess,
        [int]$TimeoutSeconds = 180
    )

    $timer = [System.Diagnostics.Stopwatch]::StartNew()
    while (!(Test-Path -LiteralPath $PidPath -PathType Leaf)) {
        if ($GradleProcess.HasExited) { throw 'Gradle exited before the game wrote presentmon.pid' }
        if ($timer.Elapsed.TotalSeconds -ge $TimeoutSeconds) {
            Stop-Process -Id $GradleProcess.Id -Force -ErrorAction SilentlyContinue
            throw "Timed out waiting for $PidPath"
        }
        Start-Sleep -Milliseconds 100
    }
    $processId = 0
    if (![int]::TryParse((Get-Content -Raw -LiteralPath $PidPath).Trim(), [ref]$processId) -or $processId -le 0) {
        throw "Invalid game PID in $PidPath"
    }
    return $processId
}

function Start-PresentMonCapture {
    param(
        [Parameter(Mandatory)][int]$ProcessId,
        [Parameter(Mandatory)][string]$OutputPath,
        [Parameter(Mandatory)][string]$LogPath,
        [Parameter(Mandatory)][string]$SessionName,
        [Parameter(Mandatory)][string]$RepoRoot,
        [string]$ExplicitPath = ''
    )

    $ErrorActionPreference = 'Stop'
    $executable = Resolve-PresentMon -ExplicitPath $ExplicitPath -RepoRoot $RepoRoot
    $arguments = @(
        '--process_id', "$ProcessId",
        '--output_file', ('"' + $OutputPath + '"'),
        '--qpc_time',
        '--v2_metrics',
        '--terminate_on_proc_exit',
        '--session_name', ('"' + $SessionName + '"'),
        '--no_console_stats'
    )
    $process = Start-Process -FilePath $executable -ArgumentList $arguments -PassThru -WindowStyle Hidden `
        -RedirectStandardOutput $LogPath -RedirectStandardError "$LogPath.err"
    return [pscustomobject]@{
        Process = $process
        Executable = $executable
        OutputPath = $OutputPath
        LogPath = $LogPath
        ProcessId = $ProcessId
        SessionName = $SessionName
    }
}

function Stop-PresentMonCapture {
    param([Parameter(Mandatory)]$Capture)

    $process = $Capture.Process
    if (!$process.HasExited -and !$process.WaitForExit(30000)) {
        Stop-Process -Id $process.Id -Force
        $process.WaitForExit()
    }
}

function Read-PresentMonProperties {
    param([Parameter(Mandatory)][string]$Path)
    $values = @{}
    foreach ($line in Get-Content -LiteralPath $Path) {
        if ($line -match '^([^=]+)=(.*)$') { $values[$matches[1]] = $matches[2] }
    }
    return $values
}

function Get-PresentMonColumnStats {
    param(
        [Parameter(Mandatory)]$Rows,
        [Parameter(Mandatory)][string]$Name
    )

    if ($Rows.Count -eq 0 -or $null -eq $Rows[0].PSObject.Properties[$Name]) { return $null }
    $values = @($Rows | ForEach-Object {
        $value = $_.$Name
        if ($null -ne $value -and $value -ne 'NA' -and $value -ne '') { [double]$value }
    } | Sort-Object)
    if ($values.Count -eq 0) { return $null }
    $median = if ($values.Count % 2) { $values[[int][Math]::Floor($values.Count / 2)] } else {
        ($values[$values.Count / 2 - 1] + $values[$values.Count / 2]) / 2
    }
    return [ordered]@{
        count = $values.Count
        median = $median
        p95 = $values[[int][Math]::Ceiling($values.Count * 0.95) - 1]
        p99 = $values[[int][Math]::Ceiling($values.Count * 0.99) - 1]
    }
}

function Complete-PresentMonCapture {
    param(
        [Parameter(Mandatory)]$Capture,
        [Parameter(Mandatory)][string]$Directory
    )

    $ErrorActionPreference = 'Stop'
    $startPath = Join-Path $Directory 'presentmon-start.properties'
    $stopPath = Join-Path $Directory 'presentmon-stop.properties'
    if (!(Test-Path -LiteralPath $Capture.OutputPath -PathType Leaf)) { throw 'PresentMon produced no CSV output' }
    if (!(Test-Path -LiteralPath $startPath -PathType Leaf)) { throw 'Missing presentmon-start.properties' }
    if (!(Test-Path -LiteralPath $stopPath -PathType Leaf)) { throw 'Missing presentmon-stop.properties' }

    $start = Read-PresentMonProperties $startPath
    $stop = Read-PresentMonProperties $stopPath
    $startTicks = [int64]$start['qpcTicks']
    $stopTicks = [int64]$stop['qpcTicks']
    if ($stopTicks -le $startTicks) { throw 'Invalid PresentMon QPC sample window' }

    $rows = @(Import-Csv -LiteralPath $Capture.OutputPath | Where-Object {
        [int64]$_.ProcessID -eq $Capture.ProcessId -and
        [int64]$_.CPUStartQPC -ge $startTicks -and
        [int64]$_.CPUStartQPC -le $stopTicks
    })
    if ($rows.Count -eq 0) { throw 'PresentMon captured no frames in the benchmark sample window' }

    $filteredPath = Join-Path $Directory 'presentmon.csv'
    $rows | Export-Csv -LiteralPath $filteredPath -NoTypeInformation -Encoding UTF8
    $betweenPresents = Get-PresentMonColumnStats $rows 'MsBetweenPresents'
    $gpuBusy = Get-PresentMonColumnStats $rows 'MsGPUBusy'
    $displayLatency = Get-PresentMonColumnStats $rows 'DisplayLatency'
    $dropped = @($rows | Where-Object { $_.DisplayedTime -eq 'NA' }).Count
    $summary = [ordered]@{
        executable = $Capture.Executable
        processId = $Capture.ProcessId
        sessionName = $Capture.SessionName
        qpcStart = $startTicks
        qpcStop = $stopTicks
        qpcFrequency = [int64]$start['frequency']
        frames = $rows.Count
        droppedFrames = $dropped
        msBetweenPresents = $betweenPresents
        msGpuBusy = $gpuBusy
        displayLatency = $displayLatency
        rawCsv = (Split-Path -Leaf $Capture.OutputPath)
        filteredCsv = (Split-Path -Leaf $filteredPath)
        log = (Split-Path -Leaf $Capture.LogPath)
    }
    $summary | ConvertTo-Json -Depth 6 | Set-Content -LiteralPath (Join-Path $Directory 'presentmon-summary.json') -Encoding UTF8
    return $summary
}

function Invoke-GradleWithPresentMon {
    param(
        [Parameter(Mandatory)][string]$FilePath,
        [Parameter(Mandatory)][string[]]$ArgumentList,
        [Parameter(Mandatory)][string]$WorkingDirectory,
        [Parameter(Mandatory)][string]$PidPath,
        [Parameter(Mandatory)][string]$Directory,
        [Parameter(Mandatory)][string]$RepoRoot,
        [Parameter(Mandatory)][string]$SessionName,
        [string]$PresentMonPath = ''
    )

    $ErrorActionPreference = 'Stop'
    $gradleLog = Join-Path $Directory 'gradle.log'
    $gradleErrorLog = Join-Path $Directory 'gradle.stderr.log'
    $presentMonLog = Join-Path $Directory 'presentmon.log'
    $presentMonOutput = Join-Path $Directory 'presentmon-raw.csv'
    foreach ($path in @($PidPath, $gradleLog, $gradleErrorLog, $presentMonLog, "$presentMonLog.err",
            $presentMonOutput, (Join-Path $Directory 'presentmon.csv'),
            (Join-Path $Directory 'presentmon-summary.json'),
            (Join-Path $Directory 'presentmon-start.properties'),
            (Join-Path $Directory 'presentmon-stop.properties'))) {
        Remove-Item -LiteralPath $path -Force -ErrorAction SilentlyContinue
    }

    $quotedArguments = ($ArgumentList | ForEach-Object { '"' + $_ + '"' }) -join ' '
    $commandLine = '/d /c ""' + $FilePath + '" ' + $quotedArguments + '"'
    $gradle = Start-Process -FilePath $env:ComSpec -ArgumentList $commandLine -WorkingDirectory $WorkingDirectory `
        -PassThru -WindowStyle Hidden -RedirectStandardOutput $gradleLog -RedirectStandardError $gradleErrorLog
    $capture = $null
    $exitCode = 1
    $completionError = $null
    try {
        $gamePid = Wait-PresentMonPid -PidPath $PidPath -GradleProcess $gradle
        $capture = Start-PresentMonCapture -ProcessId $gamePid -OutputPath $presentMonOutput `
            -LogPath $presentMonLog -SessionName $SessionName -RepoRoot $RepoRoot -ExplicitPath $PresentMonPath
        $gradle.WaitForExit()
        $exitCode = $gradle.ExitCode
    } finally {
        if ($capture) {
            Stop-PresentMonCapture $capture
            try { Complete-PresentMonCapture $capture $Directory } catch { $completionError = $_ }
        }
        if (!$gradle.HasExited) { Stop-Process -Id $gradle.Id -Force -ErrorAction SilentlyContinue }
    }
    if ($completionError -and $exitCode -eq 0) { throw $completionError }
    return $exitCode
}
