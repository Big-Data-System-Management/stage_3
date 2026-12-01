param(
    [string]$GatewayIp = '',
    [int]$GatewayPort = 80,
    [string[]]$Peers = @(),
    [int[]]$PeerPorts = @(27017, 7001, 7002, 7003),
    [int]$MaxClockOffsetSeconds = 5
)

$results = New-Object System.Collections.Generic.List[object]
function Add-Check([string]$name, [bool]$ok, [string]$detail) {
    $results.Add([pscustomobject]@{ Check = $name; Result = $(if ($ok) { 'PASS' } else { 'FAIL' }); Detail = $detail })
}

function Test-Port([string]$address, [int]$port) {
    $client = New-Object System.Net.Sockets.TcpClient
    try {
        $connect = $client.BeginConnect($address, $port, $null, $null)
        if (-not $connect.AsyncWaitHandle.WaitOne(2000)) { return $false }
        $client.EndConnect($connect)
        return $true
    } catch {
        return $false
    } finally {
        $client.Close()
    }
}

$version = docker version --format '{{.Server.Version}}' 2>$null
Add-Check 'Docker engine' ($LASTEXITCODE -eq 0 -and $version) $(if ($version) { "server $version" } else { 'Docker Desktop is not running' })

if ($version) {
    $info = docker info --format '{{.KernelVersion}}|{{.NCPU}}|{{.MemTotal}}' 2>$null
    $kernel, $cpus, $memory = $info -split '\|'
    Add-Check 'Docker resources' ([long]$memory -ge 6GB) ("kernel $kernel, $cpus CPUs, {0:N1} GB" -f ([long]$memory / 1GB))
    $gb = [long]$memory / 1GB
    $cache = [math]::Max(0.25, [math]::Round([math]::Min(1.0, ($gb - 1) * 0.15) * 4) / 4)
    $budget = [math]::Max(1, $gb - 1.5 - $cache)
    $searchMb = [math]::Max(256, [math]::Floor($budget * 0.4 / 1.3 * 4) * 256)
    $otherMb = [math]::Max(256, [math]::Floor($budget * 0.2 / 1.3 * 4) * 256)
    $memoryPlan = '-MongoCacheGB {0} -ServiceJavaOpts -Xmx{1}m -SearchJavaOpts -Xmx{2}m' -f $cache.ToString([Globalization.CultureInfo]::InvariantCulture), $otherMb, $searchMb
    Add-Check 'Memory plan' $true "for mongo + 3 services in $([math]::Round($gb, 1)) GB: $memoryPlan"
    $compose = docker compose version --short 2>$null
    Add-Check 'Docker Compose' ($LASTEXITCODE -eq 0) "version $compose"
}

$addresses = @(Get-NetIPAddress -AddressFamily IPv4 -ErrorAction SilentlyContinue | Where-Object { $_.IPAddress -like '10.22.*' } | Select-Object -ExpandProperty IPAddress)
Add-Check 'Lab address' ($addresses.Count -gt 0) $(if ($addresses) { $addresses -join ', ' } else { 'no 10.22.x.x address' })

if ($GatewayIp) {
    foreach ($port in @($GatewayPort, 61616, 8161, 8500, 7070)) {
        Add-Check "Gateway port $port" (Test-Port $GatewayIp $port) "${GatewayIp}:$port"
    }
    try {
        $response = Invoke-WebRequest -Uri "http://${GatewayIp}:8500/v1/status/leader" -UseBasicParsing -TimeoutSec 5
        $remote = [DateTimeOffset]::Parse($response.Headers['Date'])
        $offset = ([DateTimeOffset]::UtcNow - $remote).TotalSeconds
        Add-Check 'Clock offset' ([math]::Abs($offset) -le $MaxClockOffsetSeconds) ("{0:N1} s from the gateway PC (1 s resolution)" -f $offset)
    } catch {
        Add-Check 'Clock offset' $false "Consul of ${GatewayIp} did not answer"
    }
}

foreach ($peer in $Peers) {
    foreach ($port in $PeerPorts) {
        Add-Check "Peer $peer port $port" (Test-Port $peer $port) "${peer}:$port"
    }
}

$results | Format-Table -AutoSize | Out-String -Width 200 | Write-Host
$failed = @($results | Where-Object { $_.Result -eq 'FAIL' }).Count
Write-Host "$failed of $($results.Count) checks failed on $env:COMPUTERNAME"
if ($failed -gt 0) { exit 1 }
