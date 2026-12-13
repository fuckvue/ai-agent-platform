var vue = new Vue({
    el: "#app",
    data: {
        page: {},
        qo: {}
    },
    methods: {
        doPage: function (page) {
            ajaxGet("search", "/q", {currentPage: page, type: 3, keyword: getParams().keyword}, function (data) {
                vue.page = data.data.page;
                buildPage(vue.page.number + 1, vue.page.totalPages, vue.doPage)
            })
        },
        searchChange: function (type) {
            searchByType(type, $("#_j_search_input").val());
        },
        querySearch: function () {
            var params = getParams();
            ajaxGet("search", "/q", params, function (data) {
                var map = data.data;
                vue.page = map.page;
                vue.qo = map.qo;
                buildPage(vue.page.number + 1, vue.page.totalPages, vue.doPage)
            })
        }
    },
    mounted: function () {
        var params = getParams();
        this.querySearch();
    }
});

