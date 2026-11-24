$ErrorActionPreference = 'Stop'
$moduleRoot = Split-Path -Parent $PSScriptRoot
$jar = Join-Path $moduleRoot 'target\pico-terminal-simulator.jar'
if (-not (Test-Path -LiteralPath $jar)) { throw 'Package the simulator first with .\mvnw.cmd package.' }
if (-not $env:SMARTSEAT_SIM_BROKER_HOST) { throw 'Set SMARTSEAT_SIM_BROKER_HOST before running.' }

$envelope = Start-Process -FilePath 'java' -ArgumentList @('-jar', $jar, '--seat-id', '901', '--mode', 'envelope', '--scenario', 'continuous-motion') -PassThru -NoNewWindow
$legacy = Start-Process -FilePath 'java' -ArgumentList @('-jar', $jar, '--seat-id', '902', '--mode', 'legacy', '--scenario', 'continuous-motion') -PassThru -NoNewWindow
try {
    $envelope.WaitForExit()
    $legacy.WaitForExit()
    if ($envelope.ExitCode -ne 0 -or $legacy.ExitCode -ne 0) { throw 'A mixed-rollout process failed.' }
}
finally {
    if (-not $envelope.HasExited) { Stop-Process -Id $envelope.Id }
    if (-not $legacy.HasExited) { Stop-Process -Id $legacy.Id }
}
