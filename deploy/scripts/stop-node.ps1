param(
    [ValidateSet('central', 'replicated')]
    [string]$Design = 'central',
    [ValidateSet('gateway', 'worker')]
    [string]$Role = 'worker',
    [switch]$RemoveData
)

$ErrorActionPreference = 'Stop'

function Invoke-Docker {
    $ErrorActionPreference = 'Continue'
    & docker @args
    $script:dockerExit = $LASTEXITCODE
}
$folder = Join-Path (Split-Path $PSScriptRoot -Parent) $Design
$compose = Join-Path $folder "$Role-node.yml"
$previous = $env:COMPOSE_PROFILES
$env:COMPOSE_PROFILES = 'books,mongo,ingestion,indexing,search,init,tools'
try {
    $arguments = @('compose', '-f', $compose, 'down', '--remove-orphans')
    if ($RemoveData) { $arguments += '-v' }
    Invoke-Docker @arguments
    if ($dockerExit -ne 0) { throw 'docker compose down failed' }
} finally {
    $env:COMPOSE_PROFILES = $previous
}
