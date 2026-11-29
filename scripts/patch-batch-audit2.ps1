$mgr = 'G:\北大青鸟\微服务代码2\trip_cloud_52\trip-mgr-website-82\src\main\webapp'

# ============ list.html：查询按钮后插入批量按钮 ============
$p = "$mgr\views\travel\list.html"
$lines = [System.IO.File]::ReadAllLines($p, [System.Text.Encoding]::UTF8)
$out = New-Object System.Collections.Generic.List[string]
$done = $false
for ($i = 0; $i -lt $lines.Count; $i++) {
    $out.Add($lines[$i])
    if (-not $done -and $lines[$i] -match 'btn_search') {
        # 跳过本 </li>
        while ($i -lt $lines.Count - 1 -and $lines[$i] -notmatch '</li>') { $i++; $out.Add($lines[$i]) }
        $out.Add('')
        $out.Add('                            <li style="width:auto;margin-left:10px;">')
        $out.Add('                                <button @click="batchAudit(2)" class="btn btn-success btn-sm" type="button">')
        $out.Add('                                    <i class="icon-ok bigger-110"></i> 一键通过')
        $out.Add('                                </button>')
        $out.Add('                                <button @click="batchAudit(3)" class="btn btn-danger btn-sm" type="button"')
        $out.Add('                                        style="margin-left:6px">')
        $out.Add('                                    <i class="icon-remove bigger-110"></i> 一键拒绝')
        $out.Add('                                </button>')
        $out.Add('                                <button @click="selectPending" class="btn btn-default btn-sm" type="button"')
        $out.Add('                                        style="margin-left:6px">')
        $out.Add('                                    勾选本页待审核')
        $out.Add('                                </button>')
        $out.Add('                                <span style="margin-left:12px;color:#888;font-size:13px">')
        $out.Add('                                    已选 <b style="color:#f60">{{selected}}</b> 条 · 待审核共 <b style="color:#f60">{{pending}}</b> 条')
        $out.Add('                                </span>')
        $out.Add('                            </li>')
        $done = $true
    }
}
[System.IO.File]::WriteAllLines($p, $out, (New-Object System.Text.UTF8Encoding($false)))
Write-Output "list.html 按钮插入: $done"

# ============ list.js：data 字段 + 批量方法 ============
$j = "$mgr\js\vue\travel\list.js"
$jl = [System.IO.File]::ReadAllLines($j, [System.Text.Encoding]::UTF8)
$out2 = New-Object System.Collections.Generic.List[string]
$dataDone = $false
$methodsDone = $false
for ($i = 0; $i -lt $jl.Count; $i++) {
    $out2.Add($jl[$i])
    if (-not $dataDone -and $jl[$i] -match '^\s+content: ""\s*$') {
        $out2.Add('        , selected: 0')
        $out2.Add('        , pending: 0')
        $dataDone = $true
    }
    # 在 mounted 之前的 "}," 处插入方法
    if (-not $methodsDone -and $jl[$i] -match '^\s+mounted: function \(\) \{' ) {
        # 把刚加入的 mounted 行换成方法块 + mounted
        $out2.RemoveAt($out2.Count - 1)
        $methods = @'
        // ---------------- 批量审核 ----------------
        refreshSelected: function () {
            var rows = $('#bootstrap-table').bootstrapTable('getSelections') || [];
            this.selected = rows.length;
        },

        loadPending: function () {
            ajaxGet("article", "/travels/audit/pending/count", {}, function (data) {
                vue.pending = data.data || 0;
            });
        },

        // 勾选当前页里所有待审核的行
        selectPending: function () {
            var data = $('#bootstrap-table').bootstrapTable('getData') || [];
            for (var i = 0; i < data.length; i++) {
                if (data[i].state === 1) {
                    $('#bootstrap-table').bootstrapTable('check', i);
                }
            }
            this.refreshSelected();
        },

        // state: 2=通过 3=拒绝
        batchAudit: function (state) {
            var rows = $('#bootstrap-table').bootstrapTable('getSelections') || [];
            if (!rows.length) {
                layer.msg('请先勾选要处理的游记（可点「勾选本页待审核」）');
                return;
            }
            var ids = [];
            var skipped = 0;
            rows.forEach(function (r) {
                if (r.state === 1) { ids.push(r.id); } else { skipped++; }
            });
            if (!ids.length) {
                layer.msg('选中的都不是待审核状态，无需处理');
                return;
            }
            var label = state === 2 ? '通过' : '拒绝';
            var tip = '确认' + label + '选中的 ' + ids.length + ' 条游记？';
            if (skipped > 0) { tip += '<br/><span style="color:#f60">另有 ' + skipped + ' 条不是待审核，会自动跳过</span>'; }
            layer.confirm(tip, {icon: 3, title: '批量' + label}, function (index) {
                layer.close(index);
                ajaxPost("article", "/travels/audit/batch", {ids: ids.join(','), state: state}, function (res) {
                    var r = res.data || {};
                    var msg = label + '成功 ' + (r.ok || 0) + ' 条';
                    if (r.skipped) { msg += '，跳过 ' + r.skipped + ' 条'; }
                    layer.msg(msg, {icon: 1, time: 1500});
                    $('#bootstrap-table').bootstrapTable('refresh');
                    vue.refreshSelected();
                    vue.loadPending();
                });
            });
        },
'@
        foreach ($l in ($methods -split "`n")) { $out2.Add($l.TrimEnd()) }
        $out2.Add('    mounted: function () {')
        $methodsDone = $true
    }
}
[System.IO.File]::WriteAllLines($j, $out2, (New-Object System.Text.UTF8Encoding($false)))
Write-Output "list.js data: $dataDone  方法: $methodsDone"

# 页面加载时统计待审核
$txt = [System.IO.File]::ReadAllText($j, [System.Text.Encoding]::UTF8)
if ($txt -notmatch 'loadPending\(\);') {
    $txt = $txt.Replace('        this.init();', "        this.init();`r`n        this.loadPending();")
    [System.IO.File]::WriteAllText($j, $txt, (New-Object System.Text.UTF8Encoding($false)))
    Write-Output "mounted 已加 loadPending"
}
[System.IO.File]::WriteAllText("$env:TEMP\tl2.js", $txt, (New-Object System.Text.UTF8Encoding($false)))
& node --check "$env:TEMP\tl2.js" 2>&1 | Select-Object -First 3
Write-Output ("js 语法 exit=" + $LASTEXITCODE)
