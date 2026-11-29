$base = 'G:\北大青鸟\微服务代码2\trip_cloud_52'

# ============ 1) 后端：批量审核允许草稿(0) + 待审核(1) ============
$f = "$base\trip-modules\trip-modules-server-article-8020\src\main\java\com\kawa\controller\TravelController.java"
$c = [System.IO.File]::ReadAllText($f, [System.Text.Encoding]::UTF8)

$oldCond = @'
            if (db == null || db.getState() == null || db.getState() != 1) { continue; }
'@
$newCond = @'
            // 草稿(0) 和 待审核(1) 都可以批量处理；已发布/已拒绝的跳过
            if (db == null || db.getState() == null || (db.getState() != 0 && db.getState() != 1)) { continue; }
'@
if ($c.Contains($oldCond)) {
    $c = $c.Replace($oldCond, $newCond)
    Write-Output "批量条件已放宽到 0+1"
} else {
    Write-Output "批量条件锚点未匹配"
}

$oldCount = 'eq("state", 1)));'
$newCount = 'in("state", 0, 1)));'
if ($c.Contains($oldCount)) {
    $c = $c.Replace($oldCount, $newCount)
    Write-Output "计数改为 0+1"
} else {
    Write-Output "计数锚点未匹配"
}
$c = $c.Replace('待审核数量（用于按钮上的角标）', '待处理数量（草稿 + 待审核，用于按钮上的角标）')
[System.IO.File]::WriteAllText($f, $c, (New-Object System.Text.UTF8Encoding($false)))

# ============ 2) 前端逻辑 ============
$j = "$base\trip-mgr-website-82\src\main\webapp\js\vue\travel\list.js"
$jc = [System.IO.File]::ReadAllText($j, [System.Text.Encoding]::UTF8)

$jc = $jc.Replace('if (data[i].state === 1) {', 'if (data[i].state === 0 || data[i].state === 1) {')

$oldPush = @'
                if (r.state === 1) {
                    ids.push(r.id);
'@
$newPush = @'
                if (r.state === 0 || r.state === 1) {
                    ids.push(r.id);
'@
if ($jc.Contains($oldPush)) { $jc = $jc.Replace($oldPush, $newPush); Write-Output "批量筛选已放宽" } else { Write-Output "批量筛选锚点未匹配" }

$jc = $jc.Replace('if (state != 1) {', 'if (state != 0 && state != 1) {')
$jc = $jc.Replace('选中的都不是待审核状态，无需处理', '选中的都是已发布/已拒绝，无需处理')
$jc = $jc.Replace('条不是待审核，会自动跳过', '条已发布/已拒绝，会自动跳过')
$jc = $jc.Replace('勾选本页待审核', '勾选本页待处理')

[System.IO.File]::WriteAllText($j, $jc, (New-Object System.Text.UTF8Encoding($false)))

# ============ 3) 页面文案 ============
$h = "$base\trip-mgr-website-82\src\main\webapp\views\travel\list.html"
$hc = [System.IO.File]::ReadAllText($h, [System.Text.Encoding]::UTF8)
$hc = $hc.Replace('勾选本页待审核', '勾选本页待处理')
$hc = $hc.Replace('待审核共', '待处理共')
[System.IO.File]::WriteAllText($h, $hc, (New-Object System.Text.UTF8Encoding($false)))

[System.IO.File]::WriteAllText("$env:TEMP\bd.js", $jc, (New-Object System.Text.UTF8Encoding($false)))
& node --check "$env:TEMP\bd.js" 2>&1 | Select-Object -First 2
Write-Output ("js exit=" + $LASTEXITCODE)
Write-Output ("页面含待处理: " + ($hc -match '待处理共'))
