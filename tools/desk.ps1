# Calls one tool of the running AiTrader through its local MCP server and prints the result.
# For anyone with a shell on this machine: a developer, or an agent working through the IDE.
#
#   tools\desk.ps1                       lists the tools
#   tools\desk.ps1 desk_state            prints the state as JSON
#   tools\desk.ps1 desk_screenshot max_width=1200
#                                        writes build\desk\desk_screenshot.png and prints its path
#
# Arguments are key=value pairs; numbers and true/false are passed as such, everything else as text.
# A value that starts with @ names a UTF-8 file whose content is passed: text=@build\desk\answer.txt
# Exit code 0 on success, 1 when the application is not running or the tool reports an error.
param(
    [Parameter(Position = 0)] [string] $Tool = '',
    [Parameter(Position = 1, ValueFromRemainingArguments = $true)] [string[]] $Pairs = @()
)
$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = [Text.Encoding]::UTF8

$endpointFile = Join-Path $env:USERPROFILE '.ai-trader\mcp-endpoint.txt'
if (-not (Test-Path $endpointFile)) { Write-Output 'AiTrader has not written an MCP address yet; start the application once.'; exit 1 }
$url = (Get-Content $endpointFile -First 1).Trim()
$headers = @{ Accept = 'application/json, text/event-stream' }

function Send([string] $body) {
    try {
        $response = Invoke-WebRequest -UseBasicParsing -Uri $url -Method Post -ContentType 'application/json' -Headers $headers -Body ([Text.Encoding]::UTF8.GetBytes($body)) -TimeoutSec 120
    } catch {
        Write-Output "AiTrader does not answer on its MCP port: $($_.Exception.Message)"
        exit 1
    }
    $stream = $response.RawContentStream
    $stream.Position = 0
    $text = (New-Object IO.StreamReader($stream, [Text.Encoding]::UTF8)).ReadToEnd()
    if ($text -match '(?m)^data:\s*(\{.*\})\s*$') { $text = $Matches[1] }
    return @{ Headers = $response.Headers; Json = $(if ($text.Trim()) { $text | ConvertFrom-Json } else { $null }) }
}

$init = Send '{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-03-26","capabilities":{},"clientInfo":{"name":"desk.ps1","version":"1"}}}'
$headers['Mcp-Session-Id'] = $init.Headers['Mcp-Session-Id']
Send '{"jsonrpc":"2.0","method":"notifications/initialized"}' | Out-Null

if (-not $Tool) {
    foreach ($entry in (Send '{"jsonrpc":"2.0","id":2,"method":"tools/list"}').Json.result.tools) {
        $names = @($entry.inputSchema.properties.PSObject.Properties.Name) -join ', '
        Write-Output ("{0}({1}) - {2}" -f $entry.name, $names, $entry.description)
    }
    exit 0
}

$arguments = [ordered]@{}
foreach ($pair in $Pairs) {
    $split = $pair.IndexOf('=')
    if ($split -lt 1) { Write-Output "Argument without '=': $pair"; exit 1 }
    $value = $pair.Substring($split + 1)
    if ($value.StartsWith('@')) { $value = [IO.File]::ReadAllText((Resolve-Path $value.Substring(1)).Path, [Text.Encoding]::UTF8).Trim() }
    $number = 0.0
    if ($value -eq 'true') { $typed = $true }
    elseif ($value -eq 'false') { $typed = $false }
    elseif ([double]::TryParse($value, [Globalization.NumberStyles]::Float, [Globalization.CultureInfo]::InvariantCulture, [ref] $number)) { $typed = $number }
    else { $typed = $value }
    $arguments[$pair.Substring(0, $split)] = $typed
}
$call = @{ jsonrpc = '2.0'; id = 3; method = 'tools/call'; params = @{ name = $Tool; arguments = $arguments } } | ConvertTo-Json -Depth 6 -Compress
$answer = (Send $call).Json
if ($answer.error) { Write-Output "Error: $($answer.error.message)"; exit 1 }

$outDir = Join-Path (Split-Path $PSScriptRoot -Parent) 'build\desk'
$imageIndex = 0
foreach ($block in $answer.result.content) {
    if ($block.type -eq 'image') {
        New-Item -ItemType Directory -Force -Path $outDir | Out-Null
        $suffix = $(if ($imageIndex -gt 0) { "-$imageIndex" } else { '' })
        $file = Join-Path $outDir ("$Tool$suffix.png")
        [IO.File]::WriteAllBytes($file, [Convert]::FromBase64String($block.data))
        Write-Output "image: $file"
        $imageIndex++
    } else {
        Write-Output $block.text
    }
}
if ($answer.result.isError) { exit 1 }
