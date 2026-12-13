var vue = Vue.createApp({
    data: function () {
        return {
            items: [],
            checkedAt: ""
        };
    },
    computed: {
        okCount: function () {
            return this.items.filter(function (x) { return x.ok; }).length;
        }
    },
    methods: {
        checkAll: function () {
            var self = this;
            this.items.forEach(function (it) {
                it.running = true;
                it.ok = false;
                it.ms = -1;
                var start = Date.now();
                $.ajax({
                    url: it.url,
                    type: it.method || 'GET',
                    dataType: 'json',
                    timeout: 4000,
                    success: function (d) {
                        it.ms = Date.now() - start;
                        it.ok = !!(d && d.code === 200);
                        it.running = false;
                    },
                    error: function () {
                        it.ms = Date.now() - start;
                        it.ok = false;
                        it.running = false;
                    }
                });
            });
            this.checkedAt = new Date().toLocaleTimeString('zh-CN');
        },
        reloadPage: function () {
            location.reload();
        }
    },
    mounted: function () {
        var base = getServiceUrl("users");   // http://localhost:9999/users
        var host = base.replace(/\/users$/, "");
        this.items = [
            {name: '用户服务', desc: '手机号查询接口（用户库 + Redis）', url: host + '/users/user/phone/exists?phone=1', ok: false, ms: -1, running: false},
            {name: '文章服务', desc: '游记列表接口（文章库 + OSS 图片）', url: host + '/article/travels/query?current=1&size=1', ok: false, ms: -1, running: false},
            {name: '评论服务', desc: '攻略评论分页（MongoDB）', url: host + '/comment/strategies/comments/query?current=1&articleId=1', ok: false, ms: -1, running: false},
            {name: '搜索服务', desc: '全文搜索（Elasticsearch）', url: host + '/search/q?currentPage=1&type=2&keyword=%E5%B9%BF%E5%B7%9E', ok: false, ms: -1, running: false},
            {name: '数据服务', desc: '目的地分页（目的地库）', url: host + '/article/destinations?current=1&size=1', ok: false, ms: -1, running: false}
        ];
        this.checkAll();
    }
}).mount("#app");
