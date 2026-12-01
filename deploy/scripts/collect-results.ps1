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

$config = Join-Path $dir "$RunId-config.csv"
if (Test-Path $config) {
    Import-Csv $config | Format-List run_id, design, workers, worker_pcs, mongo_pcs, clients, client_pcs, users_per_client, notes | Out-Host
} else {
    Write-Host "No configuration recorded for $RunId; run record-run.ps1 so the report can give the PCs of this run"
}
$cpu = @(Get-ChildItem $dir -Filter "$RunId-cpu-*.csv" | ForEach-Object { Import-Csv $_.FullName })
if ($cpu.Count -gt 0) {
    $cpu | Format-Table node, cpu_avg, cpu_max, samples -AutoSize | Out-Host
    $busy = @($cpu | Where-Object { [double]$_.cpu_max -ge 95 })
    if ($busy.Count -gt 0) { Write-Host "Clients at 95 % CPU or more: $(($busy | ForEach-Object { $_.node }) -join ', '). The clients may be the bottleneck: add a client PC before trusting this run." }
}
