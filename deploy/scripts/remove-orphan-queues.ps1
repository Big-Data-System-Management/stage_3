[CmdletBinding(SupportsShouldProcess = $true, ConfirmImpact = 'High')]
param(
    [string]$BrokerHost = 'localhost',
    [int]$Port = 8161,
    [string]$User = 'admin',
    [string]$Password = 'admin',
    [string]$Prefix = 'Consumer.search-',
    [string]$Suffix = '.VirtualTopic.BookProcessed'
)

$ErrorActionPreference = 'Stop'
$broker = 'org.apache.activemq:type=Broker,brokerName=localhost'
$url = "http://${BrokerHost}:$Port/api/jolokia/"
$token = [Convert]::ToBase64String([Text.Encoding]::ASCII.GetBytes("${User}:$Password"))
$headers = @{ Authorization = "Basic $token"; Origin = "http://$BrokerHost" }

function Invoke-Jolokia($request) {
    $body = $request | ConvertTo-Json -Compress -Depth 5
    $response = Invoke-RestMethod -Method Post -Uri $url -Headers $headers -ContentType 'application/json' -Body $body
    if ($response.status -eq 404 -and $request.type -eq 'read') { return $null }
    if ($response.status -ne 200) { throw "Jolokia error $($response.status): $($response.error)" }
    $response.value
}

$pattern = "$broker,destinationType=Queue,destinationName=$Prefix*"
$found = Invoke-Jolokia @{ type = 'read'; mbean = $pattern; attribute = @('Name', 'ConsumerCount', 'QueueSize') }

$queues = @(@(foreach ($entry in $found.PSObject.Properties) {
    $queue = $entry.Value
    if ($queue.Name.EndsWith($Suffix)) {
        [pscustomobject]@{
            Instance = $queue.Name.Substring($Prefix.Length, $queue.Name.Length - $Prefix.Length - $Suffix.Length)
            Consumers = [int]$queue.ConsumerCount
            Pending = [long]$queue.QueueSize
            Queue = $queue.Name
        }
    }
}) | Sort-Object Queue)

if ($queues.Count -eq 0) {
    Write-Host "No queues matching $Prefix*$Suffix on $BrokerHost"
    return
}

$queues | Format-Table Instance, Consumers, Pending -AutoSize | Out-Host
$orphans = @($queues | Where-Object { $_.Consumers -eq 0 })
Write-Host "$($orphans.Count) of $($queues.Count) queues have no consumer"

foreach ($orphan in $orphans) {
    if ($PSCmdlet.ShouldProcess("$($orphan.Queue) ($($orphan.Pending) pending messages)", 'Remove queue')) {
        Invoke-Jolokia @{ type = 'exec'; mbean = $broker; operation = 'removeQueue(java.lang.String)'; arguments = @($orphan.Queue) } | Out-Null
        Write-Host "Removed $($orphan.Queue)"
    }
}
