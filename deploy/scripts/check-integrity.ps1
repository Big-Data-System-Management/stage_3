param(
    [Parameter(Mandatory = $true)]
    [string[]]$Targets,
    [int]$Count = 0,
    [int[]]$Ids = @(),
    [string]$IdsFile = '',
    [string]$BooksImage = 'ghcr.io/big-data-system-management/stage3-books:latest',
    [string[]]$Queries = @('whale', 'love war', 'independence', 'science', 'king queen'),
    [string]$Report = ''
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

function Get-StatusCode([string]$url) {
    try {
        $response = Invoke-WebRequest -Uri $url -UseBasicParsing -TimeoutSec 10
        return [int]$response.StatusCode
    } catch [System.Net.WebException] {
        if ($_.Exception.Response) { return [int]$_.Exception.Response.StatusCode }
        return 0
    }
}

$rows = @()
$missingByTarget = @{}
foreach ($target in $Targets) {
    $missing = New-Object System.Collections.Generic.List[int]
    $errors = 0
    foreach ($id in $Ids) {
        $code = Get-StatusCode "http://$target/books/$id"
        if ($code -eq 404) { $missing.Add($id) } elseif ($code -ne 200) { $errors++ }
    }
    $totals = foreach ($query in $Queries) {
        $q = [Uri]::EscapeDataString($query)
        try { (Invoke-RestMethod -Uri "http://$target/search?q=$q&limit=1" -TimeoutSec 10).total } catch { -1 }
    }
    $missingByTarget[$target] = $missing
    $rows += [pscustomobject]@{
        Target = $target
        Present = $Ids.Count - $missing.Count - $errors
        Missing = $missing.Count
        Errors = $errors
        Totals = ($totals -join ',')
    }
}

$rows | Format-Table -AutoSize | Out-Host

$complete = @($rows | Where-Object { $_.Missing -eq 0 -and $_.Errors -eq 0 }).Count -eq $rows.Count
$consistent = @($rows | Select-Object -ExpandProperty Totals -Unique).Count -eq 1
foreach ($target in $Targets) {
    $sample = @($missingByTarget[$target] | Select-Object -First 10)
    if ($sample.Count -gt 0) { Write-Host "$target is missing $($missingByTarget[$target].Count) books, for example: $($sample -join ', ')" }
}
Write-Host "Checked $($Ids.Count) books on $($Targets.Count) instances: complete=$complete consistent=$consistent"

if ($Report) {
    [pscustomobject]@{
        checked_at = (Get-Date).ToUniversalTime().ToString('o')
        books = $Ids.Count
        queries = $Queries
        complete = $complete
        consistent = $consistent
        instances = @($rows | ForEach-Object {
            [pscustomobject]@{ target = $_.Target; present = $_.Present; missing = $_.Missing; errors = $_.Errors; totals = $_.Totals; missing_ids = @($missingByTarget[$_.Target]) }
        })
    } | ConvertTo-Json -Depth 5 | Set-Content -Path $Report -Encoding UTF8
    Write-Host "Report written to $Report"
}

if (-not ($complete -and $consistent)) { exit 1 }
