# trip-integration：与 trip_cloud_52 的联调改动集

这里放的是**第三方教学项目 `trip_cloud_52`（马蜂窝克隆）上我们做的联调改动**，不是本项目的主代码。
主代码在仓库根目录（`src/main/java/com/kawa/ai/…`）。

## 为什么单独放这里

`trip_cloud_52` 是课程克隆项目（含马蜂窝的页面与素材），它的远端是老师的内网 GitLab，只能在教室网络推送。
为了改动可追溯，这里放两样东西：

| 内容 | 说明 |
| --- | --- |
| `trip-*/…` 目录 | **改动后的源码文件**（保持原项目相对路径，21 个文件） |
| `changes.diff` | 上述文件的完整 diff（相对上一版基线） |

没有放整个项目（源码 + 素材 + 课件几百 MB），只放我们动过的部分。

## 改动清单

### 后端接口（Java）

| 文件 | 改动 |
| --- | --- |
| `trip-common/…/qo/QueryObject.java` | 兼容前端 `currentPage` / `pageSize`（原只有 `current`/`size`） |
| `trip-modules-api/…/qo/TravelQuery.java` | 兼容 `orderType`（1 热度 / 2 最新）→ `orderBy` |
| `…article-8020/controller/TravelController.java` | `/travels/query` 同时返回 `totalPages`/`totalElements` |
| `…article-8020/controller/StrategyController.java` | 新增 `/strategies/content`、`/themeCds`、`/statisDataInit`、`/statisDataPersistence` |
'| `…article-8020/controller/BannerController.java` | 新增 `/banners/delete/{id}` |
| `…article-8020/controller/{Strategy,Travel}Controller.java` | 新增 `/titles?ids=` 批量标题接口（评论列表「所属攻略/游记」用） |'
| `…article-8020/controller/LocalUploadController.java` | 新增 `/uploads/{name}`：七牛不可用时提供本地图片 |
| `…article-8020/utils/QiniuUtils.java` | 七牛失败降级本地存储 + `urlOf()` 拼访问地址 |
| `…article-8020/service/impl/TravelServiceImpl.java` | 封面上传改用 `urlOf()` |
| `…search-8050/controller/SearchInitFacadeController.java` | 新增 `/dataInit`：一次同步四类数据到 ES |
| `…search-8050/init/ElasticsearchDataInitController.java` | 暴露 `initType()` 供门面调用 |
'| `…comment-8040/controller/StrategyCommentController.java` | 新增 `/comments/likes`，用 `thumbuplist` 防重复点赞 |
'| `…comment-8040/controller/CommentAdminController.java` | **新增**：运营端评论管理 `/mgr/comments/{strategy|travel}` 列表 + 删除；列表实时调 article 批量标题接口回填「所属攻略/游记」 |
| `docker-compose.yml` | comment 服务加 `TRIP_API_GATEWAY=http://trip-gateway:9999`（容器内访问网关） |''
| `…user-8010/controller/UserController.java` | 新增 `/admin/create`、`/admin/delete/{id}`、`/admin/list`（仅 level≥1000） |

### 用户端（Vue + jQuery）

| 文件 | 改动 |
| --- | --- |
| `trip-website-80/…/index.html` | 首页主题推荐六宫格；「写游记」链接 404 修复 |
| `trip-website-80/…/styles/index.css` | 主题卡片样式（马蜂窝入口卡片风格） |
| `trip-website-80/…/js/vue/system/index/index.js` | 拉取 `/strategies/themeCds` |
| `trip-website-80/…/js/vue/system/travel/detail.js` | 游记不存在时给提示，不再空白骨架 |
| `trip-website-80/…/views/travel/detail.html` | 同上 |

### 运营端（Vue + bootstrap-table）

| 文件 | 改动 |
| --- | --- |
| `trip-mgr-website-82/…/js/vue/travel/list.js` | 封面占位图 + `onerror` 兜底 |
| `trip-mgr-website-82/…/views/datainit/list.html` | 删除 5 个「…」死按钮 |
'| `trip-mgr-website-82/…/views/*/list.html`（8 个） | 移除 `ajax.googleapis.com` 的 jQuery 外链（国内不可达导致全站白屏） |
'| `trip-mgr-website-82/…/views/system/profile.html` + `js/vue/system/profile.js` | **新增**：个人设置（头像/昵称/改密、管理员可增删用户），带「保存/撤销」 |
| `trip-mgr-website-82/…/views/system/refresh.html` + `js/vue/system/refresh.js` | **新增**：配置刷新页 → 5 项服务连通性自检 |
| `trip-mgr-website-82/…/login.html` | **新增**：运营端登录页（原来没有，token 固定为占位串） |
| `trip-mgr-website-82/…/js/vue/common.js` | token 头改为读 cookie 里的真实 JWT |
| `trip-mgr-website-82/…/index.html` | 未登录跳登录页 + 顶部显示昵称/退出 |
| `…user-8010/controller/UserController.java` | 新增 `/user/profile`、`/user/profile/update`、`/user/password/change`（改密后清 Redis 会话强制重登） |
| `trip-mgr-website-82/…/views/comment/{strategy,travel}.html` | **新增**：攻略评论 / 游记评论两个管理页 |'
| `trip-mgr-website-82/…/js/vue/comment/{strategy,travel}.js` | **新增**：两页的列表与删除逻辑 |
| `trip-mgr-website-82/…/index.html` | 评论管理菜单原来指向占位文件（`Cover_management.html`），改为真实页面 |'

> 8 个 html 的外链改动只在此处列了 2 个代表文件，完整改动见 `changes.diff`。

## 怎么用

想把这批改动应用回 `trip_cloud_52`：

```bash
cd /path/to/trip_cloud_52
git apply /path/to/trip-integration/changes.diff
```

或者直接对照目录里的文件手工比较（路径已保持原样）。

## 说明

- 这些是**联调与修复**，不是从零开发；对应的问题分析见 [../docs/联调记录.md](../docs/联调记录.md)
- 未包含：图片、课件、`webapp.zip` 等二进制素材
- 部署方式：运营端/用户端静态页需要 `mvn -Pbundle package` 才会打进 jar

## 配置：容器内 vs 本机运行

评论管理要实时取「所属攻略/游记」标题，走网关调 article 服务。地址在容器内外不同：

| 场景 | `trip.api.gateway` |
| --- | --- |
| docker compose 里 | `http://trip-gateway:9999`（代码默认值） |
| 本机 `java -jar` | `http://127.0.0.1:9999` |

本机运行要显式传：

```bash
java -jar trip-modules-server-comment-8040-1.0-SNAPSHOT.jar \
  --trip.api.gateway=http://127.0.0.1:9999
```

不配的后果：列表能出，但「所属攻略/游记」列空着，日志有 `补标题失败 … Connection refused`。

详细说明见原项目文档 `docs/评论管理.md`。
## 审批下发去重

旅游网关新增基于 MySQL 的下发登记。部署时先升级网关并执行建表脚本，再开放 AI 审批。详见 [P0 升级指南](../docs/P0升级.md)。
