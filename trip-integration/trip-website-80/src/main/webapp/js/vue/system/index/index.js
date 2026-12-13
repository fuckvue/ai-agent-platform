var vue = new Vue({
    el: "#app",
    data: {
        page: {},
        themeCds: [],
        day: getIndexTime(),
        banners: [],
        page: {},
        stBanner: {}
    },
    methods: {
        imgOnError: function (event) {
            event.target.onerror = null;
            event.target.src = '/images/nopic2.jpg';
        },
        searchClick: function () {
            var type = $(".tab-selected").data("index");
            var keyword = $("#keyword").val();
            if (!keyword) {
                popup("请先输入搜索关键字");
                return;
            }
            searchByType(type, keyword);
        },
        orderBy: function (type) {
            $("#orderType").val(type);
            this.doPage(1);
        },
        changActive: function (index, event) {
            $(".show_nav").removeClass('active');
            $(".show_image").css("display", '');
            $(event.currentTarget).closest('li').addClass('active');
            $(".show_image[data-id=" + index + "]").css("display", 'list-item');
        },
        doPage: function (page) {
            var p = $("#searchForm").serialize() + "&currentPage=" + page;
            //游记分页
            ajaxGet("article", "/travels/query?" + p, {}, function (data) {
                vue.page = data.data;
                buildPage(vue.page.current, vue.page.pages, vue.doPage)
            })
        },

        //游记banner
        //主题推荐
                //主题图标：按名称关键词映射，拿不到就用默认
        themeIcon: function (name) {
            var map = {
                "户外": "🏔", "文化": "🏛", "美食": "🍜", "购物": "🛍", "摄影": "📷",
                "自驾": "🚗", "亲子": "👨‍👩‍👧", "节庆": "🎉", "必备": "🎒", "建筑": "🏯",
                "旅行主义": "✈", "休闲": "☕", "特别策划": "✨", "游学": "🎓", "邮轮": "🚢"
            };
            return map[name] || "📍";
        },
queryThemeCds: function () {
            ajaxGet("article", "/strategies/themeCds", {}, function (data) {
                vue.themeCds = data.data || [];
            })
        },

        queryTravelBanner: function () {
            ajaxGet("article", "/banners/travel", {}, function (data) {
                vue.banners = data.data;  //游记banner，前面5个
            })
        },
        //攻略banner
        queryStrategyBanner: function () {
            ajaxGet("article", "/banners/strategy", {}, function (data) {
                vue.stBanner = data.data[0];  //攻略
            })

        }

    },
    filters: {
        subStr: function (str) {
            if (str.length > 100) {
                return str.substring(0, 100) + "...";
            } else {
                return str;
            }
        }
    },
    mounted: function () {

        //游记banner
        this.queryThemeCds();
        this.queryTravelBanner();
        //攻略banner
        this.queryStrategyBanner()
        //游记分页
        this.doPage(1);
    }
});

