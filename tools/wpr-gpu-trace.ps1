param(
    [string]$OutputPath = (Join-Path $PSScriptRoot ('gpu-trace-' + (Get-Date -Format 'yyyyMMdd-HHmmss') + '.etl')),
    [ValidateRange(1, 600)]
    [int]$DurationSeconds = 30,
    [int]$ProcessId = 0
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

$identity = [Security.Principal.WindowsIdentity]::GetCurrent()
$principal = [Security.Principal.WindowsPrincipal]::new($identity)
if (!$principal.IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)) {
    throw 'DxgKrnl ETW tracing requires an elevated PowerShell session.'
}

$session = 'HeliosDxgKrnl-' + $PID + '-' + (Get-Date -Format 'yyyyMMddHHmmss')
$metadataPath = [IO.Path]::ChangeExtension($OutputPath, '.json')
New-Item -ItemType Directory -Path (Split-Path -Parent $OutputPath) -Force | Out-Null

& logman.exe create trace $session -o $OutputPath -ets -p Microsoft-Windows-DxgKrnl 0xFFFFFFFFFFFFFFFF 5
if ($LASTEXITCODE -ne 0) { throw "logman failed to create trace session $session" }

$metadata = [ordered]@{
    session = $session
    output = $OutputPath
    processId = $ProcessId
    durationSeconds = $DurationSeconds
    startedAt = (Get-Date).ToString('o')
    qpcStart = [Diagnostics.Stopwatch]::GetTimestamp()
    qpcFrequency = [Diagnostics.Stopwatch]::Frequency
    provider = 'Microsoft-Windows-DxgKrnl'
}
$metadata | ConvertTo-Json | Set-Content -LiteralPath $metadataPath -Encoding UTF8

try {
    Start-Sleep -Seconds $DurationSeconds
} finally {
    & logman.exe stop $session -ets
    if ($LASTEXITCODE -ne 0) { throw "logman failed to stop trace session $session" }
    $metadata['stoppedAt'] = (Get-Date).ToString('o')
    $metadata['qpcStop'] = [Diagnostics.Stopwatch]::GetTimestamp()
    $metadata | ConvertTo-Json | Set-Content -LiteralPath $metadataPath -Encoding UTF8
}

Write-Host "DxgKrnl trace: $OutputPath"
Write-Host "Open the ETL in GPUView after installing Windows Performance Toolkit."
