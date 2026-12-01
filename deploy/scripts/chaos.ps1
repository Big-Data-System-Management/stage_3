param(
    [Parameter(Mandatory = $true)]
    [string[]]$Container,
    [ValidateSet('kill', 'stop', 'pause', 'disconnect')]
    [string]$Action = 'kill',
    [int]$DownSeconds = 20,
    [string]$StartAt = '',
    [string[]]$CheckUrl = @(),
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
    foreach ($target in $Container) { $events.Add("$RunId,$Node,$target,$Action,$name,$now") }
    Write-Host ("{0:HH:mm:ss.fff} {1} {2} ({3})" -f [DateTimeOffset]::FromUnixTimeMilliseconds($now).LocalDateTime, ($Container -join ','), $name, $Action)
}

function Invoke-Docker([string[]]$arguments) {
    $ErrorActionPreference = 'Continue'
    docker @arguments | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "docker $($arguments -join ' ') failed" }
}

$networks = @{}
if ($Action -eq 'disconnect') {
    foreach ($target in $Container) {
        $networks[$target] = @((docker inspect -f '{{range $name, $_ := .NetworkSettings.Networks}}{{$name}} {{end}}' $target).Trim() -split ' ' | Where-Object { $_ })
    }
}

if ($StartAt) {
    $at = [datetime]::ParseExact($StartAt, 'HH:mm:ss', [Globalization.CultureInfo]::InvariantCulture)
    $wait = ($at - [datetime]::Now).TotalMilliseconds
    if ($wait -lt 0) { throw "The start time $StartAt has already passed" }
    Write-Host ("Waiting {0:N1} s until {1}" -f ($wait / 1000), $StartAt)
    Start-Sleep -Milliseconds ([int]$wait)
}

Add-Event 'down'
switch ($Action) {
    'kill' { Invoke-Docker (@('kill') + $Container) }
    'stop' { Invoke-Docker (@('stop') + $Container) }
    'pause' { Invoke-Docker (@('pause') + $Container) }
    'disconnect' { foreach ($target in $Container) { foreach ($network in $networks[$target]) { Invoke-Docker @('network', 'disconnect', '--force', $network, $target) } } }
}
Start-Sleep -Seconds $DownSeconds

Add-Event 'up'
switch ($Action) {
    'pause' { Invoke-Docker (@('unpause') + $Container) }
    'disconnect' { foreach ($target in $Container) { foreach ($network in $networks[$target]) { Invoke-Docker @('network', 'connect', $network, $target) } } }
    default { Invoke-Docker (@('start') + $Container) }
}

if ($CheckUrl.Count -gt 0) {
    $deadline = [DateTime]::Now.AddSeconds($CheckTimeoutSeconds)
    $pending = New-Object System.Collections.Generic.List[string]
    $CheckUrl | ForEach-Object { $pending.Add($_) }
    while ($pending.Count -gt 0 -and [DateTime]::Now -lt $deadline) {
        foreach ($url in @($pending)) {
            try { if ((Invoke-WebRequest -Uri $url -UseBasicParsing -TimeoutSec 2).StatusCode -eq 200) { $pending.Remove($url) | Out-Null } } catch { }
        }
        if ($pending.Count -gt 0) { Start-Sleep -Milliseconds 250 }
    }
    if ($pending.Count -eq 0) { Add-Event 'healthy' } else { Add-Event 'not_healthy'; Write-Host "Still not healthy: $($pending -join ', ')" }
}

New-Item -ItemType Directory -Force -Path $OutDir | Out-Null
$dir = (Resolve-Path $OutDir).Path
$file = "$RunId-chaos-$Node.csv"
Set-Content -Path (Join-Path $dir $file) -Value $events -Encoding ASCII

if ($GatewayIp) {
    docker run --rm -v "${dir}:/r" curlimages/curl:8.17.0 -sf --aws-sigv4 'aws:amz:us-east-1:s3' --user "${S3AccessKey}:$S3SecretKey" -T "/r/$file" "http://${GatewayIp}:7070/results/$file"
    if ($LASTEXITCODE -ne 0) { throw "Could not upload $file" }
    Write-Host "Uploaded $file to http://${GatewayIp}:7070/results"
}
