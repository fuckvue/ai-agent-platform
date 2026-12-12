var vue = new Vue({
    el: "#app",
    data: {
        content: "",
        previewImages: [],
        selected: 0,
        pending: 0
    },
    methods: {
        //查询
        search: function () {
            $('#bootstrap-table').bootstrapTable('selectPage', 1);
        },

        //初始化列表
        init: function () {
            var options = {
                url: getServiceUrl("article") + "/travels/query",
                contentType: "application/x-www-form-urlencoded",   //重要选项,必填
                uniqueId: "id",                     //每一行的唯一标识，一般为主键列
                onCheck: function () { vue.refreshSelected(); },
                onUncheck: function () { vue.refreshSelected(); },
                onCheckAll: function () { vue.refreshSelected(); },
                onUncheckAll: function () { vue.refreshSelected(); },
                striped: true, //是否显示行间隔色
                pagination: true,//是否分页
                sidePagination: 'server',//server:服务器端分页|client：前端分页
                pageNumber: 1, //当前地基页
                pageSize: 10, //每页显示数据条数
                pageList: [3, 5, 10, 15],

                paginationFirstText: "首页",
                paginationPreText: "上一页",
                paginationNextText: "下一页",
                paginationLastText: "末页",

                responseHandler: function (data) {
                    var retData = {}
                    var page = data && data.data;
                    retData.total = page ? page.total : 0;
                    retData.rows = page && Array.isArray(page.records) ? page.records : [];
                    return retData;
                },
                queryParams: function (data) {
                    var params = {};
                    if (data.limit) {
                        params.size = data.limit;
                    }
                    if (data.limit) {
                        params.current = data.offset / data.limit + 1;
                    }
                    params.keyword = $("#keyword").val();

                    return params;
                },
                columns: [{
                    checkbox: true
                },
                    {
                        field: 'id',
                        title: 'id'
                    },
                    {
                        field: 'title',
                        title: '标题'
                    },
                    {
                        field: 'destName',
                        title: '目的地'
                    },
                    {
                        field: 'coverUrl',
                        title: '封面',
                        formatter: function (value, row, index) {
                            var actions = [];
                            var coverSrc = (value && value !== 'null') ? value : '/images/default/1f178a82b9014a906c391118a1773912b31bee14.png';
                            actions.push('<img src="' + coverSrc + '" width="100px" onerror="this.onerror=null;this.src=\'/images/default/1f178a82b9014a906c391118a1773912b31bee14.png\'"/>')
                            return actions.join('');
                        }
                    },
                    {
                        field: 'author.nickname',
                        title: '作者'
                    },
                    {
                        field: 'state',
                        title: '状态',
                        formatter: function (value, row, index) {
                            if (value == 0) {
                                return "草稿";
                            } else if (value == 1) {
                                return "待审核";
                            } else if (value == 2) {
                                return "已发布";
                            } else if (value == 3) {
                                return "已拒绝";
                            }
                            return "";
                        }
                    },
                    {
                        title: '操作',
                        align: 'center',
                        formatter: function (value, row, index) {
                            var actions = [];
                            actions.push('<a title="审核" onclick="vue.audit(' + row.id + ', ' + row.state + ')" href="javascript:;"  class="btn btn-xs btn-info" ><i class="icon-anchor bigger-120"></i></a> ')
                            actions.push('<a title="查看" onclick="vue.showTravel(' + row.id + ')" href="javascript:;"  class="btn btn-xs btn-message" ><i class="icon-adjust   bigger-120"></i></a> ')
                            actions.push('<a title="删除" onclick="vue.delete(' + row.id + ')" href="javascript:;"  class="btn btn-xs btn-danger" ><i class="icon-remove bigger-120"></i></a> ')
                            return actions.join('');
                        }
                    }]
            };
            $('#bootstrap-table').bootstrapTable(options);
        },

        audit: function (id, state) {
            if (state != 0 && state != 1) {
                layer.alert("已经审核通过请勿重复审核", {
                    title: '提示框',
                    icon: 5,
                });
                return;
            } else {
                layer.open({
                    type: 1,
                    title: "游记审核",
                    maxmin: true,
                    shadeClose: true, //点击遮罩关闭层
                    area: ['600px', '200px'],
                    content: $('#auditModal'),
                    btn: ['审核'],
                    yes: function (index, layero) {
                        ajaxPost("article", "/travels/audit", {id: id, state: $("#status").val()}, function (data) {
                            window.location.reload();
                        });
                    }
                });
            }
        },

        showTravel: function (id) {
            ajaxGet("article", "/travels/content", {id: id}, function (data) {
                var content = data.data && data.data.content;
                var template = document.createElement('template');
                template.innerHTML = content && content.content || '';
                template.content.querySelectorAll('script, style, template').forEach(function (node) { node.remove(); });
                template.content.querySelectorAll('p, div, li, h1, h2, h3, br').forEach(function (node) {
                    node.after(document.createTextNode('\n'));
                });
                vue.previewImages = Array.from(template.content.querySelectorAll('img'), function (image) {
                    try {
                        var source = image.getAttribute('src');
                        if (!source) return null;
                        var url = new URL(source, location.href);
                        return url.protocol === 'https:' || url.protocol === 'http:' ? {url: url.href, alt: image.alt} : null;
                    } catch (error) {
                        return null;
                    }
                }).filter(Boolean);
                vue.content = template.content.textContent.trim();
                if (!vue.content && !vue.previewImages.length) vue.content = '这篇游记暂无正文。';
                layer.open({
                    type: 1,
                    title: "游记内容",
                    maxmin: true,
                    shadeClose: true, //点击遮罩关闭层
                    area: ['900px', '700px'],
                    content: $('#showModal'),
                    btn: ['OK'],
                    yes: function (index, layero) {
                        layer.close(index);
                    }
                });
            });
        },

        delete: function (id) {
            layer.confirm('确认要删除吗？', function (index) {
                ajaxPost("article", "/travels/delete/" + id, {}, function (data) {
                    layer.msg('已删除!', {icon: 1, time: 200}, function () {
                        location.reload();
                    });
                });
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
                if (data[i].state === 0 || data[i].state === 1) {
                    $('#bootstrap-table').bootstrapTable('check', i);
                }
            }
            this.refreshSelected();
        },

        // state: 2=通过 3=拒绝
        batchAudit: function (state) {
            var rows = $('#bootstrap-table').bootstrapTable('getSelections') || [];
            if (!rows.length) {
                layer.msg('请先勾选要处理的游记（可点「勾选本页待处理」）');
                return;
            }
            var ids = [];
            var skipped = 0;
            rows.forEach(function (r) {
                if (r.state === 0 || r.state === 1) {
                    ids.push(r.id);
                } else {
                    skipped++;
                }
            });
            if (!ids.length) {
                layer.msg('选中的都是已发布/已拒绝，无需处理');
                return;
            }
            var label = state === 2 ? '通过' : '拒绝';
            var tip = '确认' + label + '选中的 ' + ids.length + ' 条游记？';
            if (skipped > 0) {
                tip += '<br/><span style="color:#f60">另有 ' + skipped + ' 条已发布/已拒绝，会自动跳过</span>';
            }
            layer.confirm(tip, {icon: 3, title: '批量' + label}, function (index) {
                layer.close(index);
                ajaxPost("article", "/travels/audit/batch", {ids: ids.join(','), state: state}, function (res) {
                    var r = res.data || {};
                    var msg = label + '成功 ' + (r.ok || 0) + ' 条';
                    if (r.skipped) {
                        msg += '，跳过 ' + r.skipped + ' 条';
                    }
                    layer.msg(msg, {icon: 1, time: 1500});
                    $('#bootstrap-table').bootstrapTable('refresh');
                    vue.refreshSelected();
                    vue.loadPending();
                });
            });
        }
    },
    mounted: function () {
        this.init();
        this.loadPending();
    }
});
