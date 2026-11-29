# 旅游微服务系统（Docker 一键部署版）

> 已支持容器化：`docker compose up -d --build` 拉起 12 个容器（MySQL / Redis / Mongo / ES / Nacos / 6 服务 / 2 站点）。
> 详见 [docs/Docker全栈部署.md](docs/Docker全栈部署.md)。
# trip_cloud_52 · 马蜂窝旅游微服务

基于 Spring Cloud Alibaba 的旅游平台（攻略 / 游记 / 目的地 / 评论 / 搜索），
本次在原项目基础上做了两件事：

1. **启动方式现代化**：`trip-website-80`、`trip-mgr-website-82` 从 `tomcat7-maven-plugin` 跑 war，
   改成 **Spring Boot 内嵌 Tomcat 的可执行 jar**，`java -jar` 即可启动，不再依赖外部 Tomcat。
2. **新增 AI 智能体服务 `trip-ai-agent-8060`**：Agent 编排 + MCP 服务端 + RAG 知识库，
   直接复用 MySQL 里真实的攻略/游记数据，接入 DeepSeek 后可以回答开放式旅行问题。

---

## 一、模块与端口

| 模块 | 端口 | 说明 |
| --- | --- | --- |
| trip-website-80 | 80 | 用户端页面（静态站点，内嵌 Tomcat） |
| trip-mgr-website-82 | 82 | 运营后台页面（静态站点，内嵌 Tomcat） |
| trip-gateway-9999 | 9999 | 网关，统一入口 |
| trip-module-server-user-8010 | 8010 | 用户服务 |
| trip-modules-server-article-8020 | 8020 | 攻略/游记服务 |
| trip-module-server-data-8030 | 8030 | 数据统计服务 |
| trip-modules-server-comment-8040 | 8040 | 评论服务 |
| trip-module-server-search-8050 | 8050 | Elasticsearch 搜索服务 |
| **trip-ai-agent-8060** | **8060 / 8063** | **AI 智能体：Agent + MCP + RAG**（8063 = 文档知识库域） |

业务微服务（8010~8050、9999）依赖 **Nacos 8848、Redis 6379、Elasticsearch 9200、MongoDB 27017**，
这四个中间件已经装到本机（`C:\Users\zjd11\middleware`），用 `start-middleware.bat` 一键启动。
**`trip-ai-agent-8060` 只依赖 MySQL 和可选的 DeepSeek API，不启动中间件也能单独跑。**

| 中间件 | 版本 | 端口 | 用途 |
| --- | --- | --- | --- |
| Nacos | 1.2.1（本机原有，只复制配置不改版本） | 8848 | 注册中心 + 配置中心 |
| Redis | 2.8.19 | 6379 | 缓存 / 登录态 |
| Elasticsearch | 7.6.2 | 9200 | 搜索 |
| MongoDB | 4.2.2（本机原有，未改动） | 27017 | 评论 |

安装位置：Nacos `G:\nacos-server-1.2.1\nacos`、MongoDB `G:\mongodb-4.2.2`，
Redis / ES 在 `C:\Users\zjd11\middleware`（可在 `local-env.bat` 里改）。

---

## 二、环境要求

| 组件 | 版本 | 说明 |
| --- | --- | --- |
| JDK | 8 | Spring Boot 2.3.2 要求 |
| Maven | 3.6+ | 推荐 3.9.x |
| MySQL | 8.0 | 本机已装 8.0.46 |

> 本机 JDK8 / Maven 已安装到 `C:\Users\zjd11\tools`，
> `build.bat` / `start-*.bat` 会自动识别，无需额外配环境变量。

---

## 三、快速开始

### 1. 初始化数据库

```bat
init-db.bat
```

会导入 `2_资料\1_sql\trip-user.sql` 和 `trip_article.sql`，创建 `trip_user`、`trip_article` 两个库。
AI 模块自己的表（`ai_rag_doc`、`ai_rag_chunk`、`ai_rag_meta`、`ai_chat_log`）在服务启动时自动建。

### 2. 配置密钥（可选，但建议）

编辑 **`local-env.bat`**（已在 `.gitignore` 里，不会被提交）：

```bat
set "DEEPSEEK_API_KEY=sk-你的key"
set "TRIP_DB_USER=root"
set "TRIP_DB_PASSWORD=你的密码"
set "QINIU_AK=你的七牛AK"
set "QINIU_SK=你的七牛SK"
set "QINIU_BUCKET=lalala52"
```

七牛的配置用 `init-qiniu.bat` 发布到 Nacos（真实 key 只留在本地，仓库里是占位值），
详见 [docs/七牛云上传配置.md](docs/七牛云上传配置.md)。

不配 key 也能跑：Agent 会自动降级成本地规则引擎，RAG 检索完全不受影响。

### 3. 构建

```bat
build.bat
```

等价于 `mvn -B -DskipTests install`。

构建产物（**每个服务都是可执行 jar**，`java -jar` 直接跑，不需要外置 Tomcat）：

```
trip-gateway-9999/target/trip-gateway-9999-1.0-SNAPSHOT.jar
trip-modules/trip-module-server-user-8010/target/...
...
trip-ai-agent-8060/target/trip-ai-agent-8060.jar
trip-website-80/target/trip-website-80.jar
trip-mgr-website-82/target/trip-mgr-website-82.jar
```

### 4. 启动

只跑页面 + AI（不需要中间件）：

```bat
start-website.bat   :: 用户端 80 + 运营后台 82
start-ai.bat        :: AI 智能体 8060（旅游/OTA 域）
start-ai-doc.bat    :: 文档知识库 8063（上传 PDF/Word 后问答）
```

跑整套微服务（推荐）：

```bat
start-middleware.bat   :: ① Redis / MongoDB / ES / Nacos
init-nacos.bat         :: ② 把 nacos-config 里的配置发布到 Nacos
start-all.bat          :: ③ 5 个微服务 + 网关 9999 + AI 8060
```

启动后：

| 地址 | 说明 |
| --- | --- |
| http://127.0.0.1:80/login.html | 用户端登录页（账号 `15111111111` / `1111`） |
| http://127.0.0.1:8060/ai/ | AI 聊天页面（直连） |
| http://127.0.0.1:8063/ai/ | 文档知识库问答（Java 面试题等），可开联网搜索 |
| http://127.0.0.1:8063/ai/kb.html | 上传 Word / PDF 增加知识库 |
| http://127.0.0.1:9999/ai/health | 经网关访问 AI |
| http://127.0.0.1:8848/nacos/ | Nacos 控制台（nacos / nacos） |
| http://127.0.0.1:80/ | 用户端站点 |
| http://127.0.0.1:82/ | 运营后台 |

停止中间件：`stop-middleware.bat`。

细节见 [docs/本地中间件与微服务启动.md](docs/本地中间件与微服务启动.md)。

![聊天页面](docs/ai-chat.png)

---

'## 四、这次改了什么
'

### 4.1 tomcat7 → Spring Boot 内嵌 Tomcat

原来：

```xml
<packaging>war</packaging>
<plugin>
    <groupId>org.apache.tomcat.maven</groupId>
    <artifactId>tomcat7-maven-plugin</artifactId>
</plugin>
```

现在：

```xml
<packaging>jar</packaging>
<plugin>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-maven-plugin</artifactId>
</plugin>
```

启动方式对比：

| | 以前 | 现在 |
| --- | --- | --- |
| 命令 | `mvn tomcat7:run` | `java -jar trip-website-80.jar` |
| 容器 | 外置 Tomcat 7 插件 | 内嵌 Tomcat 9（随 jar 打包） |
| 部署 | 打 war 放进 Tomcat | 一个 jar + 页面目录，直接拷走 |
| 页面改动 | 重启插件 | 刷新浏览器即可（默认从磁盘读 `src/main/webapp`） |

页面默认从磁盘的 `src/main/webapp` 提供（不进 jar，构建快、jar 只有 20MB 左右）；
要「一个 jar 拷到哪都能跑」，用 `mvn -Pbundle package`，页面会打进 jar 的 `static` 目录。

细节见 [docs/启动方式改造说明.md](docs/启动方式改造说明.md)。

### 4.2 新增 AI 智能体服务

| 能力 | 实现 |
| --- | --- |
| Agent | 带工具调用的 ReAct 循环，最多 6 轮「模型 → 工具 → 模型」 |
| MCP | 服务端实现 `initialize/tools/resources/prompts`，支持 Streamable HTTP + 老版 HTTP+SSE |
| RAG | 攻略/游记清洗 → 切块 → 哈希向量 + BM25 混合检索，索引落 MySQL |
| 流式输出 | `/ai/chat/stream` 走 SSE，模型边生成边推 token，工具调用过程也实时展示 |
| 网关接入 | 注册为 `trip-ai-agent`，网关 `/ai/**`、`/mcp`、`/sse` 转发到它 |

对外接口：

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| POST | `/ai/chat` | 与智能体对话（一次性返回） |
| POST | `/ai/chat/stream` | **流式对话（SSE）** |
| POST | `/ai/rag/rebuild` | 重建知识库索引 |
| GET | `/ai/rag/search?q=&topK=` | 直接看检索结果 |
| GET | `/ai/rag/stats` | 索引状态 |
| GET | `/ai/health` | 服务自检 |
| GET | `/ai/tools` | 工具清单 |
| POST | `/mcp` | MCP 端点（Streamable HTTP） |
| GET | `/sse` + POST `/message` | MCP 老版传输 |

细节见 [docs/AI-AGENT-MCP-RAG.md](docs/AI-AGENT-MCP-RAG.md)。

---

## 五、常见问题

**Q：8080/80 端口被占用？**
`--server.port=8081` 覆盖即可。

**Q：AI 服务报「知识库没有数据」？**
先确认 `trip_article` 库已导入，再调 `POST /ai/rag/rebuild`。

**Q：没有大模型 key 会怎样？**
`/ai/health` 里 `llmConfigured=false`，回答由规则引擎生成，工具调用和 RAG 检索照常工作。

**Q：构建时报 `Unable to rename ... .jar`？**
Windows 下正在运行的服务会占住 jar。先关掉 `start-ai.bat` / `start-website.bat` 打开的窗口，再重新构建。

**Q：原来的微服务启动不了？**
它们仍然依赖 Nacos/Redis/ES（本机未安装），这属于原项目架构，本次没有改动；
AI 模块和两个站点可以独立运行。

## 4.3 运营端后台与权限分级

在原有克隆项目上补齐了运营后台，并按 `user_info.level` 分三级权限：

**新增页面**

| 页面 | 地址 | 说明 |
| --- | --- | --- |
| 登录 | `/login.html` | 原来没有登录，token 是写死的占位串 |
| 个人设置 | `/views/system/profile.html` | 头像/昵称/改密（保存/撤销），管理员可增删用户 |
| 配置刷新 | `/views/system/refresh.html` | 5 项服务连通性自检 |
| 攻略评论 / 游记评论 | `/views/comment/*.html` | 列表 + 删除，实时回填所属标题 |

**新增接口**

```
GET  /user/profile              当前登录用户
POST /user/profile/update       改昵称/头像
POST /user/password/change      改密码（成功后清会话，强制重登）
GET  /article/strategies/titles  批量标题（评论列表用）
GET  /article/travels/titles     批量标题
GET  /comment/mgr/comments/{strategy|travel}          评论分页
POST /comment/mgr/comments/{strategy|travel}/delete/{id}
POST /search/dataInit           一次同步四类数据到 ES
```

**权限控制（三层）**

```
① 前端菜单        按 level 隐藏
② 网关             GatewayAuthFilter：路径+方法 → 最低等级
③ 业务服务         AdminGuard：requireOperator() / requireAdmin()
```

等级约定：`level ≥ 1000` 管理员（全权限 + 用户管理/广告/系统），`level ≥ 11` 运营（审核/评论/增删内容），
其它为普通用户（只能看自己的个人设置）。

**测试账号**

| 账号 | 密码 | level | 角色 |
| --- | --- | --- | --- |
| 15111111111 | 1111 | 1000 | 管理员 |
| 13700000002 | 1111 | 11 | 运营 |
| 13700000001 | 1111 | 0 | 普通用户 |
