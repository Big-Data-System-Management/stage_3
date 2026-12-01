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
$sampler = Start-Job -ScriptBlock {
    while ($true) {
        $load = (Get-CimInstance Win32_Processor | Measure-Object -Property LoadPercentage -Average).Average
        "{0},{1}" -f [DateTimeOffset]::Now.ToUnixTimeMilliseconds(), $load
        Start-Sleep -Seconds 2
    }
}
docker run --rm -e ROLE=loadgen -e JAVA_OPTS=-Xmx512m -v "${dir}:/results" $WorkerImage @arguments
$loadExit = $LASTEXITCODE
Stop-Job $sampler
$samples = @(Receive-Job $sampler | ForEach-Object { $parts = $_ -split ','; [pscustomobject]@{ At = [long]$parts[0]; Load = [double]$parts[1] } })
Remove-Job $sampler
if ($loadExit -ne 0) { throw 'The load generator failed' }

$from = $startMs + $WarmupSeconds * 1000
$measured = @($samples | Where-Object { $startMs -eq 0 -or $_.At -ge $from })
if ($measured.Count -eq 0) { $measured = $samples }
$cpuAverage = [math]::Round(($measured | Measure-Object -Property Load -Average).Average, 1)
$cpuMax = ($measured | Measure-Object -Property Load -Maximum).Maximum
Write-Host "CPU of $Node during the run: average $cpuAverage %, maximum $cpuMax % ($($measured.Count) samples)"
if ($cpuMax -ge 95) { Write-Host "This client reached $cpuMax % CPU: it may be the bottleneck, not the cluster" }
$cpuFile = "$RunId-cpu-$Node.csv"
Set-Content -Path (Join-Path $dir $cpuFile) -Encoding ASCII -Value @('run_id,node,cpu_avg,cpu_max,samples', ("{0},{1},{2},{3},{4}" -f $RunId, $Node, $cpuAverage.ToString([Globalization.CultureInfo]::InvariantCulture), $cpuMax, $measured.Count))

if (-not $NoUpload) {
    foreach ($file in @("$RunId-$Node.csv", $cpuFile)) {
        docker run --rm -v "${dir}:/r" curlimages/curl:8.17.0 -sf --aws-sigv4 'aws:amz:us-east-1:s3' --user "${S3AccessKey}:$S3SecretKey" -T "/r/$file" "http://${GatewayIp}:7070/results/$file"
        if ($LASTEXITCODE -ne 0) { throw "Could not upload $file to the storage of $GatewayIp" }
    }
    Write-Host "Uploaded $RunId-$Node.csv and $cpuFile to http://${GatewayIp}:7070/results"
}
