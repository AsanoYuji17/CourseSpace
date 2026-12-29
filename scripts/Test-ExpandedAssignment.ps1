[CmdletBinding()]
param([Parameter(Mandatory=$true)][string]$AuditPath)
$ErrorActionPreference='Stop'
$audit=Get-Content -LiteralPath $AuditPath -Raw -Encoding UTF8 | ConvertFrom-Json
$expected=[Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
$fixed=@(
    'S001|DEMO_OPEN|DB101|01','S002|DEMO_OPEN|DB101|02',
    'S001|DEMO_CLOSED|DB101|01','S002|DEMO_CLOSED|DB101|01','S003|DEMO_CLOSED|DB101|01',
    'S005|DEMO_OPEN|DB101|01','S008|DEMO_CLOSED|JAVA101|01','S009|DEMO_CLOSED|NET101|01',
    'S010|DEMO_OPEN|DB101|02','S010|DEMO_OPEN|JAVA101|02','S010|DEMO_OPEN|NET101|01','S010|DEMO_OPEN|OS101|01','S010|DEMO_OPEN|DS101|01'
)
foreach ($key in $fixed) { [void]$expected.Add($key) }
# Report section 4 row order and final-column quotas, independent of SQL plan temp tables.
$quotas=@('DEMO_OPEN|DB101|01|27','DEMO_OPEN|DB101|02|16','DEMO_OPEN|JAVA101|01|30','DEMO_OPEN|JAVA101|02|11',
    'DEMO_OPEN|NET101|01|25','DEMO_OPEN|NET101|02|0','DEMO_OPEN|OS101|01|15','DEMO_OPEN|DS101|01|20','DEMO_OPEN|SE101|01|8',
    'DEMO_CLOSED|DB101|01|27','DEMO_CLOSED|JAVA101|01|24','DEMO_CLOSED|NET101|01|19')
$slot=0
foreach ($quota in $quotas) {
    $parts=$quota.Split('|')
    for ($i=0;$i -lt [int]$parts[3];$i++) {
        $student='S{0:D3}' -f (11+($slot%50))
        if (-not $expected.Add(($student+'|'+$parts[0]+'|'+$parts[1]+'|'+$parts[2]))) { throw 'Report allocation unexpectedly duplicates a seat.' }
        $slot++
    }
}
$actual=[Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
foreach ($row in $audit.enrollments) { if (-not $actual.Add(($row.student_no+'|'+$row.term_code+'|'+$row.course_code+'|'+$row.class_no))) { throw 'Duplicate persisted seat.' } }
if ($slot -ne 222 -or $audit.enrollments.Count -ne 235 -or -not $expected.SetEquals($actual)) { throw 'Persisted assignment differs from the report.' }
$history=@($audit.enrollments | Where-Object {$_.term_code -eq 'DEMO_CLOSED' -and $_.student_no -ge 'S011'} | Sort-Object student_no,course_code,class_no)
if ($history.Count -ne 70) { throw 'Expected exactly 70 ordinary historical records.' }
$state=[long]20261229
for ($i=0;$i -lt 70;$i++) {
    $state=([long]1103515245*$state+12345)%[long]2147483648
    if ($i -lt 4) {$minimum=45;$width=15} elseif($i -lt 15){$minimum=60;$width=10} elseif($i -lt 37){$minimum=70;$width=10} elseif($i -lt 61){$minimum=80;$width=10} else{$minimum=90;$width=9}
    if ([int]$history[$i].final_grade -ne ($minimum+($state%$width))) { throw 'Fixed-seed persisted grade differs from documented plan.' }
}
$now=[DateTime]::Parse($audit.summary.environment[0].database_time)
$newTimeCount=0
foreach ($term in $audit.terms) {
    $rows=@($audit.enrollments | Where-Object {$_.term_code -eq $term.term_code -and $_.student_no -ge 'S004'} | Sort-Object student_no,course_code,class_no)
    $ordinal=0
    foreach ($row in $rows) {
        $ordinal++;$actualTime=[DateTime]::Parse($row.enrolled_at);$start=[DateTime]::Parse($term.starts_at);$end=[DateTime]::Parse($term.ends_at)
        if ($actualTime -ne $start.AddSeconds($ordinal) -or $actualTime -ge $end -or $actualTime -gt $now) { throw 'New persisted enrollment time differs or is outside the valid window.' }
        $newTimeCount++
    }
}
if ($newTimeCount -ne 230) { throw 'Expected exactly 230 newly timestamped enrollments.' }
foreach ($item in @(@('S001','DB101',$null),@('S002','DB101',0),@('S003','DB101',100),@('S008','JAVA101',$null),@('S009','NET101',86))) {
    $row=@($audit.enrollments | Where-Object {$_.student_no -eq $item[0] -and $_.course_code -eq $item[1] -and $_.term_code -eq 'DEMO_CLOSED'})
    if ($row.Count -ne 1 -or $row[0].final_grade -cne $item[2]) { throw 'Fixed demonstration grade differs.' }
}
if (@($audit.enrollments | Where-Object {$_.term_code -eq 'DEMO_OPEN' -and $null -ne $_.final_grade}).Count) { throw 'Open term unexpectedly contains grades.' }
$result=[ordered]@{recordedAt=[DateTimeOffset]::Now.ToString('o');passed=$true;checks=@('235 persisted seats match all fixed rows and report round-robin assignment','70 historical ordinary grades match fixed seed 20261229','230 new timestamps match stable ordering, term windows and database time','fixed NULL/0/100/86 grade slots and open-term NULLs preserved');legacyTimestampExceptionsPreserved=3}
$result | ConvertTo-Json -Depth 5 | Set-Content -LiteralPath (Join-Path (Split-Path -Parent ([IO.Path]::GetFullPath($AuditPath))) 'independent-assignment.json') -Encoding UTF8
Write-Host 'Independent persisted-data checks: 4 passed, 0 failed.'
