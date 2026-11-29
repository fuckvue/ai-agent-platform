$base = 'G:\北大青鸟\微服务代码2\trip_cloud_52'

# ============ 1) 后端：批量审核允许草稿(0) + 待审核(1) ============
$f = "$base\trip-modules\trip-modules-server-article-8020\src\main\java\com\kawa\controller\TravelController.java"
$c = [System.IO.File]::ReadAllText($f, [System.Text.Encoding]::UTF8)

$old = '            if (db == null || db.getState() == null || db.getState() != 1) { continue; }'
$new = '            // 草稿(0) 和 待审核(1) 都可以批量处理；已发布/已拒绝的跳过'
if ($c.Contains($old)) { $c = $c.Replace($old, $new); Write-Output "批量条件已放宽" } else { Write-Output "批量条件锚点未匹配" }

$new2 = '            if (db == null || db.getState() == null || (db.getState() != 0 && db.getState() != 1)) { continue; }'
$c = $c.Replace($new, $new2 + "`r`n" + '            // 草稿(0) 和 待审核(1) 都可以批量处理；已发布/已拒绝的跳过')

# 计数接口：改为统计 草稿 + 待审核
$oldCount = 'new com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<Travel>().eq("state", 1)));'
$newCount = 'new com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<Travel>().in("state", 0, 1)));'
if ($c.Contains($oldCount)) { $c = $c.Replace($oldCount, $newCount); Write-Output "计数改为 0+1" } else { Write-Output "计数锚点未匹配" }
$c = $c.Replace('运营端-游记管理-待审核数量（用于按钮上的角标）', '运营端-游记管理-待处理数量（草稿 + 待审核，用于按钮上的角标）')

[System.IO.File]::WriteAllText($f, $c, (New-Object System.Text.UTF8Encoding($false)))

# ============ 2) 前端：勾选/批量 同时覆盖 0 和 1 ============
$j = "$base\trip-mgr-website-82\src\main\webapp\js\vue\travel\list.js"
$jc = [System.IO.File]::ReadAllText($j, [System.Text.Encoding]::UTF8)

# 勾选本页：state 0 或 1
$jc = $jc.Replace('                if (data[i].state === 1) {', '                if (data[i].state === 0 || data[i].state === 1) {')
# 批量：筛选条件
$jc = $jc.Replace('                if (r.state === 1) {
                    ids.push(r.id);', '                if (r.state === 0 || r.state === 1) {
                    ids.push(r.id);')
# 单条审核：允许草稿
$jc = $jc.Replace('            if (state != 1) {
                layer.alert("已经审核通过请勿重复审核", {', '            if (state != 0 && state != 1) {
                layer.alert("已经审核通过请勿重复审核", {')
# 文案
$jc = $jc.Replace("layer.msg('选中的都不是待审核状态，无需处理');", "layer.msg('选中的都是已发布/已拒绝，无需处理');")
$jc = $jc.Replace("tip += '<br/><span style=\"color:#f60\">另有 ' + skipped + ' 条不是待审核，会自动跳过</span>';", "tip += '<br/><span style=\"color:#f60\">另有 ' + skipped + ' 条已发布/已拒绝，会自动跳过</span>';")
$jc = $jc.Replace("layer.msg('请先勾选要处理的游记（可点「勾选本页待审核」）');", "layer.msg('请先勾选要处理的游记（可点「勾选本页待处理」）');")

[System.IO.File]::WriteAllText($j, $jc, (New-Object System.Text.UTF8Encoding($false)))

# ============ 3) 页面文案：待审核 → 待处理 ============
$h = "$base\trip-mgr-website-82\src\main\webapp\views\travel\list.html"
$hc = [System.IO.File]::ReadAllText($h, [System.Text.Encoding]::UTF8)
$hc = $hc.Replace('勾选本页待审核', '勾选本页待处理')
$hc = $hc.Replace('待审核共', '待处理共')
[System.IO.File]::WriteAllText($h, $hc, (New-Object System.Text.UTF8Encoding($false)))

Write-Output ("js 语法检查:")
[System.IO.File]::WriteAllText("$env:TEMP\ba.js", $jc, (New-Object System.Text.UTF8Encoding($false)))
& node --check "$env:TEMP\ba.js" 2>&1 | Select-Object -First 2
Write-Output ("exit=" + $LASTEXITCODE)
