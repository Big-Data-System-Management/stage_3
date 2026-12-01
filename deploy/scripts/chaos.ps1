param(
    [Parameter(Mandatory = $true)]
    [string]$Container,
    [ValidateSet('kill', 'stop', 'pause', 'disconnect')]
    [string]$Action = 'kill',
    [int]$DownSeconds = 20,
    [string]$CheckUrl = '',
    [int]$CheckTimeoutSeconds = 180,
    [Parameter(Mandatory = $true)]
    [string]$RunId,
    [string]$GatewayIp = '',
    [string]$Node = $env:COMPUTERNAME,
    [string]$OutDir = '.\results',
    [string]$S3AccessKey = 'stage3',
    [string]$S3SecretKey = 'stage3-secret'
)

$ErrorActionPreference = 'Stop'
$events = New-Object System.Collections.Generic.List[string]
$events.Add('run_id,node,container,action,event,epoch_ms')

function Add-Event([string]$name) {
    $now = [DateTimeOffset]::Now.ToUnixTimeMilliseconds()
    $events.Add("$RunId,$Node,$Container,$Action,$name,$now")
    Write-Host ("{0:HH:mm:ss.fff} {1} {2} ({3})" -f [DateTimeOffset]::FromUnixTimeMilliseconds($now).LocalDateTime, $Container, $name, $Action)
}

function Invoke-Docker([string[]]$arguments) {
    docker @arguments | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "docker $($arguments -join ' ') failed" }
}

$networks = @()
if ($Action -eq 'disconnect') {
    $networks = @((docker inspect -f '{{range $name, $_ := .NetworkSettings.Networks}}{{$name}} {{end}}' $Container).Trim() -split ' ' | Where-Object { $_ })
}

Add-Event 'down'
switch ($Action) {
    'kill' { Invoke-Docker @('kill', $Container) }
    'stop' { Invoke-Docker @('stop', $Container) }
    'pause' { Invoke-Docker @('pause', $Container) }
    'disconnect' { foreach ($network in $networks) { Invoke-Docker @('network', 'disconnect', '--force', $network, $Container) } }
}
Start-Sleep -Seconds $DownSeconds

Add-Event 'up'
switch ($Action) {
    'pause' { Invoke-Docker @('unpause', $Container) }
    'disconnect' { foreach ($network in $networks) { Invoke-Docker @('network', 'connect', $network, $Container) } }
    default { Invoke-Docker @('start', $Container) }
}

if ($CheckUrl) {
    $deadline = [DateTime]::Now.AddSeconds($CheckTimeoutSeconds)
    $healthy = $false
    while (-not $healthy -and [DateTime]::Now -lt $deadline) {
        try { $healthy = (Invoke-WebRequest -Uri $CheckUrl -UseBasicParsing -TimeoutSec 2).StatusCode -eq 200 } catch { Start-Sleep -Milliseconds 250 }
    }
    if ($healthy) { Add-Event 'healthy' } else { Add-Event 'not_healthy' }
}

New-Item -ItemType Directory -Force -Path $OutDir | Out-Null
$dir = (Resolve-Path $OutDir).Path
$file = "$RunId-chaos-$Node-$Container.csv"
Set-Content -Path (Join-Path $dir $file) -Value $events -Encoding ASCII

if ($GatewayIp) {
    docker run --rm -v "${dir}:/r" curlimages/curl:8.17.0 -sf --aws-sigv4 'aws:amz:us-east-1:s3' --user "${S3AccessKey}:$S3SecretKey" -T "/r/$file" "http://${GatewayIp}:7070/results/$file"
    if ($LASTEXITCODE -ne 0) { throw "Could not upload $file" }
    Write-Host "Uploaded $file to http://${GatewayIp}:7070/results"
}
