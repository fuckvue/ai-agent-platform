$mgr = 'G:\北大青鸟\微服务代码2\trip_cloud_52\trip-mgr-website-82\src\main\webapp'

# ---------------- 1) 页面：工具栏加批量按钮 ----------------
$p = "$mgr\views\travel\list.html"
$c = [System.IO.File]::ReadAllText($p, [System.Text.Encoding]::UTF8)
$old = @'
                            <li style="width:90px;">
                                <button @click="search" class="btn_search" type="button"><i class="icon-search"></i>查询
                                </button>
                            </li>
'@
$new = @'
                            <li style="width:90px;">
                                <button @click="search" class="btn_search" type="button"><i class="icon-search"></i>查询
                                </button>
                            </li>

                            <li style="width:auto;margin-left:10px;">
                                <button @click="batchAudit(2)" class="btn btn-success btn-sm" type="button">
                                    <i class="icon-ok bigger-110"></i> 一键通过
                                </button>
                                <button @click="batchAudit(3)" class="btn btn-danger btn-sm" type="button"
                                        style="margin-left:6px">
                                    <i class="icon-remove bigger-110"></i> 一键拒绝
                                </button>
                                <button @click="selectPending" class="btn btn-default btn-sm" type="button"
                                        style="margin-left:6px">
                                    勾选本页待审核
                                </button>
                                <span style="margin-left:12px;color:#888;font-size:13px">
                                    已选 <b style="color:#f60">{{selected}}</b> 条 · 待审核共 <b style="color:#f60">{{pending}}</b> 条
                                </span>
                            </li>
'@
if ($c.Contains($old)) {
    $c = $c.Replace($old, $new)
    [System.IO.File]::WriteAllText($p, $c, (New-Object System.Text.UTF8Encoding($false)))
    Write-Output "list.html 工具栏已加批量按钮"
} else {
    Write-Output "list.html 锚点未匹配"
}

# ---------------- 2) JS：批量审核逻辑 ----------------
$j = "$mgr\js\vue\travel\list.js"
$c2 = [System.IO.File]::ReadAllText($j, [System.Text.Encoding]::UTF8)

if ($c2 -notmatch 'batchAudit') {
    $c2 = $c2.Replace('    data: {
        content: ""
    },', '    data: {
        content: "",
        selected: 0,
        pending: 0
    },')
    $c2 = $c2.Replace('    mounted: function () {
        this.init();
    }', @'
    mounted: function () {
        this.init();
        this.loadPending();
    }
'@)
    # 在 methods 末尾（delete 方法后）追加批量方法
    $anchor = @'
        delete: function (id) {
            layer.confirm('确认要删除吗？', function (index) {
                ajaxPost("article", "/travels/delete/" + id, {}, function (data) {
                    layer.msg('已删除!', {icon: 1, time: 200}, function () {
                        location.reload();
                    });
                })
            });
        }
'@
    $addition = @'
        delete: function (id) {
            layer.confirm('确认要删除吗？', function (index) {
                ajaxPost("article", "/travels/delete/" + id, {}, function (data) {
                    layer.msg('已删除!', {icon: 1, time: 200}, function () {
                        location.reload();
                    });
                })
            });
        },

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
        }
'@
    if ($c2.Contains($anchor)) {
        $c2 = $c2.Replace($anchor, $addition)
        Write-Output "list.js 批量方法已加"
    } else {
        Write-Output "list.js 方法锚点未匹配"
    }
}

# 列表勾选时更新计数
if ($c2 -notmatch 'onCheck:') {
    $c2 = $c2.Replace('                uniqueId: "id",', @'
                uniqueId: "id",
                onCheck: function () { vue.refreshSelected(); },
                onUncheck: function () { vue.refreshSelected(); },
                onCheckAll: function () { vue.refreshSelected(); },
                onUncheckAll: function () { vue.refreshSelected(); },
'@)
    Write-Output "列表勾选事件已加"
}

[System.IO.File]::WriteAllText($j, $c2, (New-Object System.Text.UTF8Encoding($false)))
[System.IO.File]::WriteAllText("$env:TEMP\tl.js", $c2, (New-Object System.Text.UTF8Encoding($false)))
& node --check "$env:TEMP\tl.js" 2>&1 | Select-Object -First 3
Write-Output ("js 语法 exit=" + $LASTEXITCODE)
