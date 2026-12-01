param(
    [Parameter(Mandatory = $true)]
    [string]$GatewayIp,
    [int]$GatewayPort = 80,
    [Parameter(Mandatory = $true)]
    [string]$RunId,
    [string]$StartAt = '',
    [int]$Users = 8,
    [int]$WarmupSeconds = 10,
    [int]$DurationSeconds = 60,
    [string]$Node = $env:COMPUTERNAME,
    [string]$OutDir = '.\results',
    [string]$WorkerImage = 'ghcr.io/big-data-system-management/stage3-worker:latest',
    [string]$S3AccessKey = 'stage3',
    [string]$S3SecretKey = 'stage3-secret',
    [switch]$NoUpload
)

$ErrorActionPreference = 'Stop'

$startMs = 0
if ($StartAt) {
    $local = [datetime]::ParseExact($StartAt, 'HH:mm:ss', [Globalization.CultureInfo]::InvariantCulture)
    $startMs = [DateTimeOffset]::new($local).ToUnixTimeMilliseconds()
    if ($startMs -lt [DateTimeOffset]::Now.ToUnixTimeMilliseconds()) { throw "The start time $StartAt has already passed" }
}

New-Item -ItemType Directory -Force -Path $OutDir | Out-Null
$dir = (Resolve-Path $OutDir).Path
$arguments = @('--run-id', $RunId, '--node', $Node, '--targets', "http://${GatewayIp}:$GatewayPort", '--queries', '/app/queries.txt',
    '--users', $Users, '--warmup-s', $WarmupSeconds, '--duration-s', $DurationSeconds, '--start-at', $startMs, '--out-dir', '/results')
docker run --rm -e ROLE=loadgen -e JAVA_OPTS=-Xmx512m -v "${dir}:/results" $WorkerImage @arguments
if ($LASTEXITCODE -ne 0) { throw 'The load generator failed' }

$file = "$RunId-$Node.csv"
if (-not $NoUpload) {
    docker run --rm -v "${dir}:/r" curlimages/curl:8.17.0 -sf --aws-sigv4 'aws:amz:us-east-1:s3' --user "${S3AccessKey}:$S3SecretKey" -T "/r/$file" "http://${GatewayIp}:7070/results/$file"
    if ($LASTEXITCODE -ne 0) { throw "Could not upload $file to the storage of $GatewayIp" }
    Write-Host "Uploaded $file to http://${GatewayIp}:7070/results"
}
