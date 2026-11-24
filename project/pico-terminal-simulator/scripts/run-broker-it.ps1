$ErrorActionPreference = 'Stop'
$moduleRoot = Split-Path -Parent $PSScriptRoot
$compose = Join-Path $moduleRoot 'broker\docker-compose.yml'

try {
    docker compose -f $compose up -d --wait
    $env:SMARTSEAT_SIM_IT_HOST = '127.0.0.1'
    $env:SMARTSEAT_SIM_IT_PORT = '18883'
    & (Join-Path $moduleRoot 'mvnw.cmd') -B verify -Pbroker-it
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
}
finally {
    docker compose -f $compose down --volumes
}
