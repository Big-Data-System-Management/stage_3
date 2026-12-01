param(
    [Parameter(Mandatory = $true)]
    [string]$GatewayIp,
    [Parameter(Mandatory = $true)]
    [string]$RunId,
    [string]$OutDir = '.\results',
    [string]$WorkerImage = 'ghcr.io/big-data-system-management/stage3-worker:latest',
    [string]$S3AccessKey = 'stage3',
    [string]$S3SecretKey = 'stage3-secret'
)

$ErrorActionPreference = 'Stop'

$runDir = Join-Path $OutDir $RunId
New-Item -ItemType Directory -Force -Path $runDir | Out-Null
$dir = (Resolve-Path $runDir).Path
$sign = @('-sf', '--aws-sigv4', 'aws:amz:us-east-1:s3', '--user', "${S3AccessKey}:$S3SecretKey")

$listing = docker run --rm curlimages/curl:8.17.0 @sign "http://${GatewayIp}:7070/results?list-type=2&prefix=$RunId-"
if ($LASTEXITCODE -ne 0) { throw "Could not list the results of $RunId on $GatewayIp" }
$keys = @([regex]::Matches(($listing -join ''), '<Key>([^<]+)</Key>') | ForEach-Object { $_.Groups[1].Value })
if ($keys.Count -eq 0) { throw "No results for $RunId on $GatewayIp" }

foreach ($key in $keys) {
    docker run --rm -v "${dir}:/r" curlimages/curl:8.17.0 @sign -o "/r/$key" "http://${GatewayIp}:7070/results/$key"
    if ($LASTEXITCODE -ne 0) { throw "Could not download $key" }
}
Write-Host "Downloaded $($keys.Count) files: $($keys -join ', ')"

docker run --rm -e ROLE=loadreport -v "${dir}:/results" $WorkerImage --dir /results --run-id $RunId --out /results/summary.csv --timeline /results/timeline.csv
if ($LASTEXITCODE -ne 0) { throw 'The report failed' }
Write-Host "Summary in $(Join-Path $dir 'summary.csv') and timeline in $(Join-Path $dir 'timeline.csv')"
