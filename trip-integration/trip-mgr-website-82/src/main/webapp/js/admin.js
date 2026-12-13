(function () {
  "use strict";
  if (!AdminSession.token() || AdminSession.token() === "token") {
    location.replace("/login.html");
    return;
  }
  var groups = [
    {
      name: "工作台",
      icon: "layui-icon-console",
      path: "/dashboard",
      level: 0,
    },
    {
      name: "目的地管理",
      icon: "layui-icon-location",
      level: 11,
      items: [
        { name: "区域管理", path: "/views/region/list.html" },
        { name: "目的地管理", path: "/views/destination/list.html" },
      ],
    },
    {
      name: "攻略管理",
      icon: "layui-icon-read",
      level: 11,
      items: [
        { name: "攻略主题", path: "/views/strategyTheme/list.html" },
        { name: "攻略分类", path: "/views/strategyCatalog/list.html" },
        { name: "攻略明细", path: "/views/strategy/list.html" },
      ],
    },
    {
      name: "游记管理",
      icon: "layui-icon-survey",
      level: 11,
      items: [{ name: "游记审核", path: "/views/travel/list.html" }],
    },
    {
      name: "评论管理",
      icon: "layui-icon-dialogue",
      level: 11,
      items: [
        { name: "攻略评论", path: "/views/comment/strategy.html" },
        { name: "游记评论", path: "/views/comment/travel.html" },
      ],
    },
    {
      name: "广告管理",
      icon: "layui-icon-carousel",
      level: 1000,
      items: [{ name: "轮播图管理", path: "/views/banner/list.html" }],
    },
    {
      name: "系统管理",
      icon: "layui-icon-set",
      level: 0,
      items: [
        { name: "个人设置", path: "/views/system/profile.html" },
        { name: "系统自检", path: "/views/system/refresh.html", level: 1000 },
        { name: "数据管理", path: "/views/datainit/list.html", level: 1000 },
      ],
    },
  ];
  var stats = [
    {
      name: "目的地",
      icon: "layui-icon-location",
      color: "green",
      path: "/views/destination/list.html",
      url: "/article/destinations?current=1&size=1",
    },
    {
      name: "旅行攻略",
      icon: "layui-icon-read",
      color: "blue",
      path: "/views/strategy/list.html",
      url: "/article/strategies/query?current=1&size=1",
    },
    {
      name: "旅行游记",
      icon: "layui-icon-survey",
      color: "purple",
      path: "/views/travel/list.html",
      url: "/article/travels/query?current=1&size=1",
    },
    {
      name: "待审核游记",
      icon: "layui-icon-time",
      color: "orange",
      path: "/views/travel/list.html",
      url: "/article/travels/audit/pending/count",
    },
  ].map(function (stat) {
    return Object.assign({ value: null, error: false }, stat);
  });
  var links = [
    {
      name: "游记审核",
      description: "审核与发布旅行内容",
      icon: "layui-icon-survey",
      color: "green",
      path: "/views/travel/list.html",
      level: 11,
    },
    {
      name: "攻略管理",
      description: "维护目的地旅行灵感",
      icon: "layui-icon-read",
      color: "blue",
      path: "/views/strategy/list.html",
      level: 11,
    },
    {
      name: "目的地管理",
      description: "管理区域与旅行地点",
      icon: "layui-icon-location",
      color: "orange",
      path: "/views/destination/list.html",
      level: 11,
    },
    {
      name: "评论管理",
      description: "关注旅行者的声音",
      icon: "layui-icon-dialogue",
      color: "purple",
      path: "/views/comment/strategy.html",
      level: 11,
    },
    {
      name: "轮播图管理",
      description: "更新首页推荐内容",
      icon: "layui-icon-carousel",
      color: "blue",
      path: "/views/banner/list.html",
      level: 1000,
    },
    {
      name: "个人设置",
      description: "维护资料与账号安全",
      icon: "layui-icon-user",
      color: "green",
      path: "/views/system/profile.html",
      level: 0,
    },
  ];
  var app = Vue.createApp({
    data: function () {
      return {
        user: AdminSession.user(),
        currentPath: "/dashboard",
        framePath: "",
        childPath: "",
        collapsed: false,
        mobileMenu: false,
        accountOpen: false,
        expanded: ["目的地管理"],
        stats: stats,
        websiteUrl: AdminSession.website,
        workflow: [
          {
            icon: "layui-icon-edit",
            title: "完善旅行内容",
            text: "维护目的地分类与攻略，让旅行信息更完整。",
          },
          {
            icon: "layui-icon-survey",
            title: "处理待审核游记",
            text: "查看旅行者提交的游记，审核后发布精彩内容。",
          },
          {
            icon: "layui-icon-dialogue",
            title: "关注用户反馈",
            text: "查看攻略和游记评论，维护友好的交流环境。",
          },
        ],
      };
    },
    computed: {
      level: function () {
        return Number(this.user.level) || 0;
      },
      roleName: function () {
        return this.level >= 1000
          ? "管理员"
          : this.level >= 11
            ? "运营人员"
            : "普通用户";
      },
      userName: function () {
        return String(this.user.nickname || this.user.phone || "运营伙伴");
      },
      greeting: function () {
        var h = new Date().getHours();
        return h < 12 ? "上午好" : h < 18 ? "下午好" : "晚上好";
      },
      dateLabel: function () {
        return new Date().toLocaleDateString("zh-CN", {
          year: "numeric",
          month: "long",
          day: "numeric",
          weekday: "long",
        });
      },
      visibleGroups: function () {
        var level = this.level;
        return groups
          .filter(function (g) {
            return level >= g.level;
          })
          .map(function (g) {
            return Object.assign({}, g, {
              items:
                g.items &&
                g.items.filter(function (i) {
                  return level >= (i.level || 0);
                }),
            });
          });
      },
      quickLinks: function () {
        var level = this.level;
        return links.filter(function (item) {
          return level >= item.level;
        });
      },
      visibleStats: function () {
        return this.level >= 11 ? this.stats : [];
      },
      activeGroup: function () {
        var current = this.currentPath;
        var group = groups.find(function (g) {
          return (
            g.path === current ||
            (g.items &&
              g.items.some(function (i) {
                return i.path === current;
              }))
          );
        });
        return group ? group.name : "内容管理";
      },
      pageTitle: function () {
        var editorTitles = {
          "/views/strategy/add.html": "添加攻略",
          "/views/strategy/edit.html": "编辑攻略",
          "/views/banner/add.html": "添加轮播图",
          "/views/banner/edit.html": "编辑轮播图",
        };
        if (editorTitles[this.childPath]) return editorTitles[this.childPath];
        var current = this.currentPath;
        var item = groups
          .flatMap(function (g) {
            return g.items || [g];
          })
          .find(function (i) {
            return i.path === current;
          });
        return item ? item.name : "内容编辑";
      },
    },
    methods: {
      toggleSidebar: function () {
        if (window.innerWidth <= 600) {
          this.mobileMenu = !this.mobileMenu;
          return;
        }
        this.collapsed = !this.collapsed;
        try {
          localStorage.setItem("trip-admin-collapsed", String(this.collapsed));
        } catch (error) {
          /* Navigation also works without storage. */
        }
      },
      toggleGroup: function (name) {
        if (this.collapsed) this.collapsed = false;
        var index = this.expanded.indexOf(name);
        if (index < 0) this.expanded.push(name);
        else this.expanded.splice(index, 1);
      },
      navigate: function () {
        var requested = location.hash.slice(1) || "/dashboard";
        var allowed = this.visibleGroups
          .flatMap(function (g) {
            return g.items || [g];
          })
          .some(function (i) {
            return i.path === requested;
          });
        this.currentPath = allowed ? requested : "/dashboard";
        this.framePath =
          this.currentPath === "/dashboard" ? "" : this.currentPath;
        this.childPath = this.framePath;
        if (requested !== this.currentPath)
          history.replaceState(null, "", "#/dashboard");
        if (!this.expanded.includes(this.activeGroup))
          this.expanded.push(this.activeGroup);
        this.mobileMenu = false;
        this.accountOpen = false;
        document.title = this.pageTitle + " · 旅行运营中心";
      },
      goHome: function () {
        location.hash = "/dashboard";
      },
      refresh: function () {
        if (this.currentPath === "/dashboard") this.loadStats();
        else {
          var frame = document.getElementById("iframe");
          if (frame) frame.contentWindow.location.reload();
        }
      },
      frameLoaded: function (event) {
        var frame = event.target;
        var doc = frame.contentDocument;
        if (doc && doc.title) document.title = doc.title + " · 旅行运营中心";
        try {
          this.childPath = frame.contentWindow.location.pathname;
        } catch (error) {
          /* Retain the current workspace path. */
        }
      },
      loadStats: function () {
        if (this.level < 11) return;
        this.stats.forEach(async function (stat) {
          stat.error = false;
          stat.value = null;
          try {
            var result = await AdminSession.request(stat.url);
            var value =
              typeof result === "number"
                ? result
                : result &&
                  (result.total !== undefined
                    ? result.total
                    : result.totalElements);
            if (!Number.isFinite(Number(value)) || value === undefined)
              throw new Error("统计数据格式异常");
            stat.value = Number(value).toLocaleString("zh-CN");
          } catch (error) {
            stat.error = true;
          }
        });
      },
      logout: function () {
        layui.layer.confirm(
          "确定退出当前账号？",
          { icon: 3, title: "退出登录" },
          function () {
            AdminSession.clear();
            location.replace("/login.html");
          },
        );
      },
    },
    mounted: async function () {
      try {
        this.collapsed =
          localStorage.getItem("trip-admin-collapsed") === "true";
      } catch (error) {
        /* Keep the default layout. */
      }
      window.addEventListener("hashchange", this.navigate);
      window.addEventListener(
        "admin-profile-updated",
        function () {
          this.user = AdminSession.user();
        }.bind(this),
      );
      this.navigate();
      try {
        this.user = await AdminSession.request("/users/user/profile");
        AdminSession.saveUser(this.user);
        this.navigate();
      } catch (error) {
        layui.layer.msg("账号信息暂时无法更新，请检查服务连接");
      }
      this.loadStats();
    },
  });
  app.mount("#admin-app");
})();
