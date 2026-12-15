param(
    [string]$Report = "$PSScriptRoot/../target/perf-queue-luna-2cpu-2g.json",
    [decimal]$UsdPln = 4.15
)
# Standard GPT-5.6 Luna prices in USD per million tokens, short prompts, 2026-12-15.
$ErrorActionPreference = 'Stop'
$data = Get-Content -Raw -LiteralPath $Report | ConvertFrom-Json
$count = $data.summary.unique
if (!$count -or !$data.usage.Count -or $data.usage.Count -ne $data.summary.answer[0]) {
    throw 'Expected a successful live benchmark with usage for every response.'
}
$ordinary = $cached = $short = $long = $outputTokens = 0
foreach ($u in $data.usage) {
    $details = $u.input_tokens_details
    $write = $details.cache_write_tokens_details
    if ($u.input_tokens -gt 272000 -or
        [int]$details.cache_write_tokens -ne ([int]$write.ttl_30m_tokens + [int]$write.ttl_12h_tokens)) {
        throw 'Unsupported pricing tier or missing cache details.'
    }
    $ordinary += $u.input_tokens - [int]$details.cached_tokens - [int]$details.cache_write_tokens
    $cached += [int]$details.cached_tokens
    $short += [int]$write.ttl_30m_tokens
    $long += [int]$write.ttl_12h_tokens
    $outputTokens += $u.output_tokens
}
$total = ($ordinary * 0.20d + $cached * 0.02d + $short * 0.25d + $long * 0.50d + $outputTokens * 1.20d) / 1000000
[pscustomobject]@{
    Conversations = $count
    Responses = $data.usage.Count
    InputTokens = $ordinary + $cached + $short + $long
    OutputTokens = $outputTokens
    TotalUSD = $total
    AverageUSD = $total / $count
    AveragePLN = $total * $UsdPln / $count
    PerThousandPLN = $total * $UsdPln * 1000 / $count
}
