param([switch]$Live,[switch]$Outage,[ValidateRange(1,50)][int]$Series=3,[ValidateSet(1,2)][int]$Cpu=2,[ValidateSet(2,3)][int]$RamGiB=2)
$ErrorActionPreference='Stop'
Set-Location "$PSScriptRoot/.."
$label=if($Live){'luna'}else{"local-$Series"}
if ($Outage) {
 if ($Live) {throw 'Use simulated model for outage tests'}
 $label='outage'
 $Series=2
}
$label = "queue-$label-${Cpu}cpu-${RamGiB}g"
$mode=if($Outage){'outage'}else{'normal'}
$report="$PWD/target/perf-$label"
$provider='http://127.0.0.1:18089/v1'
$model=if($Live){'gpt-5.6-luna'}else{'demo'}
$wire=if($Live){'responses'}else{'completions'}
$rounds=if($Live){3}else{8}
$cycles=if($Live){1}else{$Series}
$collector=$null
$mock=$null
${previousKey}=$env:LLM_API_KEY
try {
 $env:LLM_API_KEY=if($Live){(Get-Content -Raw "$HOME/openai_token.txt").Trim()}else{'fake'}
 $collector=docker run -d --rm --cpus $Cpu --memory "${RamGiB}g" --memory-swap "${RamGiB}g" --user 1000830000:0 --read-only --tmpfs /tmp:rw,exec,mode=1777,size=768m --mount "type=bind,source=$PWD/target/test.crt,target=/app/public.crt,readonly" -e LLM_API_KEY -e LLM_MODEL=$model -e LLM_BASE_URL=$provider -e LLM_WIRE_API=$wire -e JIRA_BASE_URL=http://127.0.0.1:18089 -e JIRA_ISSUE=TEST-1 -e JIRA_TOKEN=fake feedback-agent:campaign
 Remove-Item Env:LLM_API_KEY
 if($collector -notmatch '^[a-f0-9]{64}$'){throw 'Collector startup failed'}
 $mock=docker run -d --rm --network "container:$collector" --mount "type=bind,source=$PWD/tests/jira.py,target=/mock.py,readonly" --mount "type=bind,source=$PWD/tests/performance.py,target=/perf.py,readonly" python:3.12-alpine python /mock.py
 if($mock -notmatch '^[a-f0-9]{64}$'){throw 'Simulator startup failed'}
 $ready = $false
 for ($n=0; $n -lt 90; $n++) {
    docker exec $mock python -c "import json,urllib.request; assert json.load(urllib.request.urlopen('http://127.0.0.1:8080/actuator/health/readiness',timeout=2))['status']=='UP'" 2>$null
    if ($LASTEXITCODE -eq 0) { $ready=$true; break }
    Start-Sleep 1
 }
 if (!$ready) { throw 'Collector readiness check failed' }
 $counters='cat /sys/fs/cgroup/memory/memory.usage_in_bytes /sys/fs/cgroup/memory/memory.max_usage_in_bytes /sys/fs/cgroup/memory/memory.failcnt /sys/fs/cgroup/cpuacct/cpuacct.usage /sys/fs/cgroup/cpu/cpu.stat'
 docker exec $collector sh -c $counters | Tee-Object "$report-before.txt"
 docker exec -d $collector sh -c 'while true; do read t rest < /proc/uptime; read cpu < /sys/fs/cgroup/cpuacct/cpuacct.usage; read mem < /sys/fs/cgroup/memory/memory.usage_in_bytes; echo $t $cpu $mem >> /tmp/perf; sleep 0.25; done'
 docker exec $mock python /perf.py $rounds $cycles $mode > "$report.json"
 $testExit=$LASTEXITCODE
 docker exec $collector sh -c $counters | Tee-Object "$report-after.txt"
 docker logs $collector 2>&1 | Select-String 'Turn failed|Pending upload|SDK session cleanup' | Set-Content "$report-errors.txt"
 docker logs $mock 2>&1 | Set-Content "$report-jira.txt"
 docker exec $collector cat /tmp/perf > "$report-samples.txt"
 docker exec $collector df -h /tmp
 if($testExit){throw 'Test failed'}
} finally {
 $env:LLM_API_KEY=$previousKey
 if($mock -match '^[a-f0-9]{64}$'){docker stop -t 1 $mock}
 if($collector -match '^[a-f0-9]{64}$'){docker stop -t 2 $collector}
}
