$ErrorActionPreference = 'Stop'
$moduleRoot = Split-Path -Parent $PSScriptRoot
$compose = Join-Path $moduleRoot 'broker\docker-compose.yml'
$jar = Join-Path $moduleRoot 'target\pico-terminal-simulator.jar'
$evidence = Join-Path $moduleRoot 'target\outage-evidence.ndjson'
if (Test-Path -LiteralPath $evidence) { throw "Evidence already exists: $evidence" }

try {
    docker compose -f $compose up -d --wait
    # A named scenario keeps the child independent of this script's stdin. Starting
    # interactive mode from Start-Process would otherwise observe EOF and exit cleanly.
    $process = Start-Process -FilePath 'java' -ArgumentList @('-jar', $jar, '--broker-host', '127.0.0.1', '--broker-port', '18883', '--seat-id', '903', '--scenario', 'idle-heartbeat', '--debug', '--evidence', $evidence) -PassThru -NoNewWindow
    Start-Sleep -Seconds 3
    docker compose -f $compose stop mosquitto
    Start-Sleep -Seconds 3
    if ($process.HasExited) { throw 'Simulator exited during broker outage.' }
    docker compose -f $compose start mosquitto
    if (-not $process.WaitForExit(20000)) { throw 'Simulator did not recover and finish within 20 seconds.' }
    if ($process.ExitCode -ne 0) { throw "Simulator recovery scenario failed with exit code $($process.ExitCode)." }
}
finally {
    if ($process -and -not $process.HasExited) { Stop-Process -Id $process.Id }
    docker compose -f $compose down --volumes
}

$events = Get-Content -LiteralPath $evidence | ForEach-Object { $_ | ConvertFrom-Json }
if (-not ($events.event -contains 'connection_lost')) { throw 'No connection_lost event was recorded.' }
if (-not ($events.event -contains 'connected')) { throw 'No recovered connected event was recorded.' }
Write-Output "Verified broker outage/recovery evidence at $evidence"
