param(
    [ValidateSet('central', 'replicated')]
    [string]$Design = 'central',
    [ValidateSet('gateway', 'worker')]
    [string]$Role = 'worker',
    [string]$GatewayIp = '',
    [string[]]$Profiles = @('books', 'ingestion', 'indexing', 'search'),
    [string[]]$MongoMembers = @(),
    [string]$NodeIp = '',
    [string]$NodeId = $env:COMPUTERNAME,
    [int]$GatewayPort = 80,
    [string]$Tag = 'latest',
    [string]$BooksTag = 'latest',
    [string]$SearchJavaOpts = '-Xmx3g',
    [string]$ServiceJavaOpts = '-Xmx2g',
    [int]$SnapshotWaitMs = 60000,
    [double]$MongoCacheGB = 1,
    [string]$SearchCheckPath = '/status',
    [switch]$InitReplicaSet,
    [switch]$NoPull
)

$ErrorActionPreference = 'Stop'

function Invoke-Docker {
    $ErrorActionPreference = 'Continue'
    & docker @args
    $script:dockerExit = $LASTEXITCODE
}
$folder = Join-Path (Split-Path $PSScriptRoot -Parent) $Design
$compose = Join-Path $folder "$Role-node.yml"

if (-not $NodeIp) {
    $NodeIp = @(Get-NetIPAddress -AddressFamily IPv4 -ErrorAction SilentlyContinue |
        Where-Object { $_.IPAddress -like '10.22.*' } | Select-Object -ExpandProperty IPAddress) | Select-Object -First 1
    if (-not $NodeIp) { throw 'Could not find an address 10.22.x.x on this PC; pass -NodeIp' }
}
if ($Role -eq 'gateway' -and -not $GatewayIp) { $GatewayIp = $NodeIp }
if (-not $GatewayIp) { throw 'Pass -GatewayIp with the address of the gateway PC' }
if ($Design -eq 'central' -and $Role -eq 'worker' -and $MongoMembers.Count -eq 0) { throw 'Pass -MongoMembers with the ip:27017 of every replica set member' }

$values = [ordered]@{
    NODE_ID = $NodeId
    NODE_IP = $NodeIp
    GATEWAY_IP = $GatewayIp
    GATEWAY_PORT = $GatewayPort
    COMPOSE_PROFILES = ($Profiles -join ',')
    WORKER_TAG = $Tag
    BROKER_TAG = $Tag
    GATEWAY_TAG = $Tag
    BOOKS_TAG = $BooksTag
    SERVICE_JAVA_OPTS = $ServiceJavaOpts
    SEARCH_JAVA_OPTS = $SearchJavaOpts
    SEARCH_CHECK_PATH = $SearchCheckPath
    SNAPSHOT_WAIT_MS = $SnapshotWaitMs
    MONGO_CACHE_GB = $MongoCacheGB.ToString([Globalization.CultureInfo]::InvariantCulture)
    BOOK_SOURCE = '/app/books'
}
if ($MongoMembers.Count -gt 0) { $values['MONGO_MEMBERS'] = ($MongoMembers -join ',') }
$envFile = Join-Path $folder '.env'
$values.GetEnumerator() | ForEach-Object { "$($_.Key)=$($_.Value)" } | Set-Content -Path $envFile -Encoding ASCII
Write-Host "Wrote $envFile for $NodeId ($NodeIp), gateway $GatewayIp, profiles $($values.COMPOSE_PROFILES)"

if (-not $NoPull) {
    Invoke-Docker compose -f $compose pull
    if ($dockerExit -ne 0) { throw 'docker compose pull failed' }
}
Invoke-Docker compose -f $compose up -d
if ($dockerExit -ne 0) { throw 'docker compose up failed' }
if ($InitReplicaSet) {
    $deadline = [DateTime]::Now.AddSeconds(90)
    while ((docker inspect -f '{{.State.Health.Status}}' stage3-mongo 2>$null) -ne 'healthy') {
        if ([DateTime]::Now -gt $deadline) { throw 'The MongoDB member of this PC is not healthy' }
        Start-Sleep -Seconds 2
    }
    Invoke-Docker compose -f $compose run --rm replica-set-init
    if ($dockerExit -ne 0) { throw 'The replica set could not be initiated; check that every member is up' }
}
Invoke-Docker compose -f $compose ps
