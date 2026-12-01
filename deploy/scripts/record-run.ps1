param(
    [Parameter(Mandatory = $true)]
    [string]$RunId,
    [Parameter(Mandatory = $true)]
    [ValidateSet('central', 'replicated')]
    [string]$Design,
    [Parameter(Mandatory = $true)]
    [string]$GatewayIp,
    [Parameter(Mandatory = $true)]
    [string[]]$WorkerPcs,
    [Parameter(Mandatory = $true)]
    [string[]]$ClientPcs,
    [string[]]$MongoPcs = @(),
    [int]$UsersPerClient = 8,
    [int]$DurationSeconds = 60,
    [string]$Notes = '',
    [string]$OutDir = '.\results',
    [string]$S3AccessKey = 'stage3',
    [string]$S3SecretKey = 'stage3-secret'
)

$ErrorActionPreference = 'Stop'

New-Item -ItemType Directory -Force -Path $OutDir | Out-Null
$dir = (Resolve-Path $OutDir).Path
$file = "$RunId-config.csv"
$header = 'run_id,design,gateway,workers,worker_pcs,mongo_pcs,clients,client_pcs,users_per_client,duration_s,notes,recorded_at'
$row = '{0},{1},{2},{3},{4},{5},{6},{7},{8},{9},"{10}",{11}' -f $RunId, $Design, $GatewayIp, $WorkerPcs.Count, ($WorkerPcs -join ' '),
    ($MongoPcs -join ' '), $ClientPcs.Count, ($ClientPcs -join ' '), $UsersPerClient, $DurationSeconds, ($Notes -replace '"', "'"),
    [DateTimeOffset]::Now.ToString('o')
Set-Content -Path (Join-Path $dir $file) -Encoding UTF8 -Value @($header, $row)

docker run --rm -v "${dir}:/r" curlimages/curl:8.17.0 -sf --aws-sigv4 'aws:amz:us-east-1:s3' --user "${S3AccessKey}:$S3SecretKey" -T "/r/$file" "http://${GatewayIp}:7070/results/$file"
if ($LASTEXITCODE -ne 0) { throw "Could not upload $file to the storage of $GatewayIp" }
Write-Host "Recorded ${RunId}: $Design, $($WorkerPcs.Count) workers ($($WorkerPcs -join ', ')), $($ClientPcs.Count) clients x $UsersPerClient users"
