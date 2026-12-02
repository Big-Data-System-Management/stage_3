param(
    [Parameter(Mandatory = $true)]
    [string]$GatewayIp,
    [Parameter(Mandatory = $true)]
    [ValidatePattern('^[A-Za-z0-9_-]+$')]
    [string]$Label,
    [string[]]$Container = @('stage3-ingestion', 'stage3-indexing', 'stage3-search', 'stage3-gateway'),
    [string]$Node = $env:COMPUTERNAME,
    [string]$OutDir = '.\logs',
    [string]$S3AccessKey = 'stage3',
    [string]$S3SecretKey = 'stage3-secret',
    [switch]$Download
)

$ErrorActionPreference = 'Stop'

if ($Download) { $OutDir = Join-Path $OutDir $Label }
New-Item -ItemType Directory -Force -Path $OutDir | Out-Null
$dir = (Resolve-Path $OutDir).Path
$sign = @('-sf', '--aws-sigv4', 'aws:amz:us-east-1:s3', '--user', "${S3AccessKey}:$S3SecretKey")
$prefix = "logs-$Label-"

if ($Download) {
    $listing = docker run --rm curlimages/curl:8.17.0 @sign "http://${GatewayIp}:7070/results?list-type=2&prefix=$prefix"
    if ($LASTEXITCODE -ne 0) { throw "Could not list the logs of $Label on $GatewayIp" }
    $keys = @([regex]::Matches(($listing -join ''), '<Key>([^<]+)</Key>') | ForEach-Object { $_.Groups[1].Value })
    if ($keys.Count -eq 0) { throw "No logs for $Label on $GatewayIp" }
    foreach ($key in $keys) {
        docker run --rm -v "${dir}:/r" curlimages/curl:8.17.0 @sign -o "/r/$key" "http://${GatewayIp}:7070/results/$key"
        if ($LASTEXITCODE -ne 0) { throw "Could not download $key" }
    }
    Write-Host "Downloaded $($keys.Count) files to ${dir}: $($keys -join ', ')"
    return
}

$existing = @(docker ps -a --format '{{.Names}}')
if ($LASTEXITCODE -ne 0) { throw 'docker ps failed; is Docker Desktop running?' }
$files = New-Object System.Collections.Generic.List[string]
Push-Location $dir
try {
    foreach ($name in $Container) {
        if ($existing -notcontains $name) { continue }
        $file = "$prefix$Node-$name.log"
        cmd /c "docker logs --timestamps $name > $file 2>&1"
        if ($LASTEXITCODE -ne 0) { throw "Could not save the logs of $name" }
        $files.Add($file)
    }
    if ($existing -contains 'stage3-consul') {
        $file = "$prefix$Node-consul-search.json"
        try {
            $catalog = Invoke-WebRequest -Uri 'http://localhost:8500/v1/catalog/service/search' -UseBasicParsing -TimeoutSec 5
            Set-Content -Path $file -Value $catalog.Content -Encoding ASCII
            $files.Add($file)
        } catch {
            Write-Host "Could not save the search instances registered in Consul: $($_.Exception.Message)"
        }
    }
} finally {
    Pop-Location
}
if ($files.Count -eq 0) { throw "None of $($Container -join ', ') exists on this PC" }

foreach ($file in $files) {
    docker run --rm -v "${dir}:/r" curlimages/curl:8.17.0 @sign -T "/r/$file" "http://${GatewayIp}:7070/results/$file"
    if ($LASTEXITCODE -ne 0) { throw "Could not upload $file to the storage of $GatewayIp" }
}
Write-Host "Saved $($files.Count) files in $dir and uploaded them to http://${GatewayIp}:7070/results: $($files -join ', ')"
