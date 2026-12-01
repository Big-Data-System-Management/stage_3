param(
    [string]$BrokerHost = 'localhost',
    [int]$Port = 8161,
    [string]$User = 'admin',
    [string]$Password = 'admin',
    [int]$Count = 0,
    [int[]]$Ids = @(),
    [string]$IdsFile = '',
    [string]$BooksImage = 'ghcr.io/big-data-system-management/stage3-books:latest',
    [string]$Node = $env:COMPUTERNAME
)

$ErrorActionPreference = 'Stop'

if ($Ids.Count -eq 0) {
    if ($IdsFile) {
        $Ids = Get-Content $IdsFile | Where-Object { $_ -match '^\d+$' } | ForEach-Object { [int]$_ }
    } else {
        $Ids = docker run --rm $BooksImage cat /books/ids.txt | Where-Object { $_ -match '^\d+$' } | ForEach-Object { [int]$_ }
        if ($LASTEXITCODE -ne 0) { throw "Could not read the book ids from $BooksImage" }
    }
}
if ($Count -gt 0) { $Ids = @($Ids | Select-Object -First $Count) }
if ($Ids.Count -eq 0) { throw 'No book ids to request' }

$token = [Convert]::ToBase64String([Text.Encoding]::ASCII.GetBytes("${User}:$Password"))
$headers = @{ Authorization = "Basic $token"; Origin = "http://$BrokerHost" }
$url = "http://${BrokerHost}:$Port/api/message/VirtualTopic.BookRequested?type=topic"

$watch = [Diagnostics.Stopwatch]::StartNew()
foreach ($id in $Ids) {
    $body = '{"book_id":' + $id + ',"node":"' + $Node + '"}'
    Invoke-RestMethod -Method Post -Uri $url -Headers $headers -ContentType 'text/plain' -Body $body | Out-Null
}
Write-Host ("Published BookRequested for {0} books (first {1}, last {2}) in {3:N1} s" -f $Ids.Count, $Ids[0], $Ids[-1], $watch.Elapsed.TotalSeconds)
