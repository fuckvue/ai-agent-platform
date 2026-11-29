var vue = new Vue({
    el: "#app",
    data: {},
    methods: {
        search: function () {
            $('#bootstrap-table').bootstrapTable('selectPage', 1);
        },
        init: function () {
            var options = {
                url: getServiceUrl("comment") + "/mgr/comments/strategy",
                contentType: "application/x-www-form-urlencoded",
                uniqueId: "id",
                striped: true,
                pagination: true,
                sidePagination: 'server',
                pageNumber: 1,
                size: 10,
                pageList: [5, 10, 20],
                paginationFirstText: "首页",
                paginationPreText: "上一页",
                paginationNextText: "下一页",
                paginationLastText: "末页",
                responseHandler: function (data) {
                    return {
                        total: data.data.total,
                        rows: data.data.records
                    };
                },
                queryParams: function (data) {
                    return {
                        current: data.limit ? (data.offset / data.limit + 1) : 1,
                        size: data.limit || 10,
                        keyword: $("#keyword").val()
                    };
                },
                columns: [
                    {field: 'id', title: 'id', width: 220},
                    {
                        field: 'content', title: '评论内容', formatter: function (value) {
                            return '<div class="cm-content">' + (value || '') + '</div>';
                        }
                    },
                    {field: 'strategyTitle', title: '所属攻略', width: 200, formatter: function (v, row) {
                        return v || ('攻略 #' + row.strategyId);
                    }},
                    {field: 'nickname', title: '评论人', width: 110},
                    {field: 'thumbupnum', title: '点赞', width: 70},
                    {field: 'createTime', title: '时间', width: 160, formatter: function (v) {
                        if (!v) return '';
                        return new Date(v).toLocaleString('zh-CN');
                    }},
                    {
                        title: '操作', width: 100, formatter: function (value, row) {
                            return '<a class="btn btn-xs btn-danger" onclick="vue.del(\'' + row.id + '\')">删除</a>';
                        }
                    }
                ]
            };
            $('#bootstrap-table').bootstrapTable(options);
        },
        del: function (id) {
            layer.confirm('确定删除这条评论？', {icon: 3, title: '提示'}, function (index) {
                layer.close(index);
                ajaxPost("comment", "/mgr/comments/strategy/delete/" + id, {}, function () {
                    layer.msg('已删除');
                    $('#bootstrap-table').bootstrapTable('refresh');
                });
            });
        }
    },
    mounted: function () {
        this.init();
    }
});
