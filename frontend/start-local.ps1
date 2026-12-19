# Uses only the existing, git-ignored demo environment in this checkout.
[CmdletBinding()]
param([switch]$BackendOnly)
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$demo = Join-Path $root '.local/demo'

function Test-XqListener([int]$Port) {
    $client = [System.Net.Sockets.TcpClient]::new()
    try {
        $task = $client.ConnectAsync('127.0.0.1', $Port)
        return ($task.Wait(400) -and $client.Connected)
    } catch { return $false }
    finally { $client.Dispose() }
}

function Wait-XqListeners([int[]]$Ports) {
    $until = (Get-Date).AddSeconds(120)
    do {
        $missing = @($Ports | Where-Object { -not (Test-XqListener $_) })
        if (-not $missing.Count) { return }
        Start-Sleep -Seconds 2
    } while ((Get-Date) -lt $until)
    throw "Local ports still unavailable: $missing. Check .local/demo and Docker logs."
}

foreach ($item in 'launch.py','local.json','RealTimeService-local.jar') {
    if (-not (Test-Path -LiteralPath (Join-Path $demo $item))) {
        throw "Missing local demo asset: $item. See frontend/README.md."
    }
}
$services = [ordered]@{UserService=8104;RealTimeService=8102;GateWay=10010;OfflineDataService=8101;RedPacketService=8103}
foreach ($name in $services.Keys) {
    if (-not (Test-Path -Path (Join-Path $root "$name/target/*.jar"))) {
        throw "Build $name first. See docs/BUILD.md."
    }
}

$names = @('xq-db80','xq-redis','xq-nacos','xq-kafka','xq-canal-local')
$existing = docker ps -a --filter 'label=demo=xunqiao-local' --format '{{.Names}}'
if ($LASTEXITCODE -ne 0) { throw 'Start Docker Desktop first.' }
foreach ($name in $names) {
    if ($existing -notcontains $name) { throw "Missing labeled demo container: $name" }
}
$running = docker ps --filter 'label=demo=xunqiao-local' --format '{{.Names}}'
foreach ($name in $names) {
    if ($running -notcontains $name) {
        docker start $name
        if ($LASTEXITCODE -ne 0) { throw "Failed to start $name" }
    }
}
if ($existing -contains 'xq-mail-v11') {
    if ($running -notcontains 'xq-mail-v11') { docker start xq-mail-v11 }
    Wait-XqListeners @(15225,18025)
    $env:SMTP_HOST='127.0.0.1'
    $env:SMTP_PORT='15225'
    $env:SMTP_USERNAME='notify@example.com'
    $env:SPRING_MAIL_PROPERTIES_MAIL_SMTP_AUTH='false'
    $env:VITE_XQ_LOCAL_MAIL='1'
}
Wait-XqListeners @(13306,16379,18848,19848,19092,11111)
$needed = @($services.Keys | Where-Object { -not (Test-XqListener $services[$_]) })
if ($needed.Count) {
    if ($needed -contains 'RealTimeService' -and (Test-XqListener 9101)) {
        throw 'Port 9101 is occupied. Check the existing Netty instance.'
    }
    $backup = Join-Path $demo ("backup-" + (Get-Date -Format yyyyMMddHHmmss))
    New-Item -ItemType Directory -Path $backup | Out-Null
    foreach ($name in $needed) {
        foreach ($ext in '.log','.pid','-local.jar') {
            $source = Join-Path $demo ($name+$ext)
            if ((Test-Path -LiteralPath $source) -and ($ext -ne '-local.jar' -or $name -eq 'UserService')) {
                Copy-Item -LiteralPath $source -Destination $backup
            }
        }
    }
    python (Join-Path $demo 'launch.py') @needed
    if ($LASTEXITCODE -ne 0) { throw 'Demo launcher failed.' }
}
Wait-XqListeners @(8101,8102,8103,8104,9101,10010)
Write-Host 'Local backend ports are listening. Service discovery can take a few more seconds.'
if (-not $BackendOnly) {
    Push-Location $PSScriptRoot
    try {
        if (-not (Test-Path -LiteralPath 'node_modules/vite/bin/vite.js')) {
            npm.cmd ci
            if ($LASTEXITCODE -ne 0) { throw 'npm ci failed.' }
        }
        npm.cmd run dev
    } finally { Pop-Location }
}
