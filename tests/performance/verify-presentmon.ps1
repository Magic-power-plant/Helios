$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

. (Join-Path $PSScriptRoot 'presentmon.ps1')
$root = Join-Path (Split-Path -Parent (Split-Path -Parent $PSScriptRoot)) 'build/manual-checks/presentmon'
New-Item -ItemType Directory -Path $root -Force | Out-Null

@'
Application,ProcessID,CPUStartQPC,MsBetweenPresents,MsGPUBusy,DisplayLatency,DisplayedTime
java.exe,4242,1000,NA,1.0,2.0,16.0
java.exe,4242,1100,10.0,2.0,3.0,16.0
java.exe,4242,1200,11.0,NA,4.0,NA
java.exe,9999,1150,99.0,99.0,99.0,16.0
'@ | Set-Content -LiteralPath (Join-Path $root 'presentmon-raw.csv') -Encoding UTF8
"qpcTicks=1050`nfrequency=10000000" | Set-Content -LiteralPath (Join-Path $root 'presentmon-start.properties') -Encoding ASCII
"qpcTicks=1250`nfrequency=10000000" | Set-Content -LiteralPath (Join-Path $root 'presentmon-stop.properties') -Encoding ASCII

$capture = [pscustomobject]@{
    Process = $null
    Executable = 'PresentMon.exe'
    OutputPath = Join-Path $root 'presentmon-raw.csv'
    LogPath = Join-Path $root 'presentmon.log'
    ProcessId = 4242
    SessionName = 'synthetic'
}
$summary = Complete-PresentMonCapture $capture $root
if ($summary.frames -ne 2 -or $summary.droppedFrames -ne 1) { throw 'Unexpected PresentMon frame filtering' }
if ($summary.msBetweenPresents.median -ne 10.5) { throw 'Unexpected PresentMon median' }
if ($summary.msGpuBusy.median -ne 2.0) { throw 'Unexpected PresentMon GPU median' }
if (!(Test-Path -LiteralPath (Join-Path $root 'presentmon.csv'))) { throw 'Missing filtered PresentMon CSV' }
Write-Host 'PresentMon capture trimming: OK'
