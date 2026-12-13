# trip_cloud_52 · 旅游微服务平台

旅游站点提供目的地浏览、攻略、游记、评论和站内搜索。运营后台负责内容与用户管理，独立的 `ai-agent-platform` 提供旅游问答、语音输入和图片识别。

[访问入口](#访问入口) · [快速启动](#快速启动) · [近期改动](#近期改动) · [AI-助手与多模态搜索](#ai-助手与多模态搜索) · [后台与权限](#后台与权限) · [常见问题](#常见问题) · [专项文档](#专项文档)

## 访问入口

| 入口 | 默认地址 | 用途 |
| --- | --- | --- |
| 旅游站点 | [localhost](http://localhost/) | 浏览目的地、攻略及游记，使用站内搜索 |
| 运营后台 | [localhost:82](http://localhost:82/) | 管理内容、审核评论、同步搜索索引 |
| 独立 AI 助手 | [localhost:8080/ui/](http://localhost:8080/ui/) | Vue 3 聊天界面，支持语音和图片 |
| 业务网关 | `http://localhost:9999` | 统一转发旅游业务接口 |

### 技术栈与模块

| 范围 | 当前实现 |
| --- | --- |
| 旅游业务 | JDK 8、Spring Boot 2.3.2、Spring Cloud Alibaba |
| 旅游前台与运营后台 | 两个独立站点，由 Spring Boot 内嵌 Tomcat 提供页面。运营后台使用 Vue 3 和 Layui |
| 独立 AI 平台 | `ai-agent-platform`，JDK 17、Spring Boot 3.4.5、Vue 3，自带 Docker 编排 |

业务服务的内部端口依次为用户 `8010`、文章 `8020`、数据 `8030`、评论 `8040` 和搜索 `8050`。基础设施包括 MySQL、Redis、MongoDB、Elasticsearch 和 Nacos。根 Compose 将 MySQL 映射到宿主机 `3307`，Nacos 控制台使用 `8848`。

## 快速启动

### Docker 部署

在本仓库根目录运行，首次启动需构建旅游服务镜像。

```powershell
docker compose up -d --build
docker compose ps
```

新建 MySQL 数据卷时，容器会执行 `docker/init/` 中的初始化脚本。已有环境继续使用原数据卷。停止服务并保留数据可用 `docker compose stop`。完整编排和初始化流程见 [Docker 全栈部署](docs/Docker全栈部署.md)。

### 接入独立 AI 平台

旅游站及网关启动后，切换到同级的 `ai-agent-platform` 仓库。两个 Compose 项目通过 `trip-cloud_default` 网络连接，AI 平台在容器内通过 `http://trip-gateway:9999` 访问旅游业务。

新环境使用默认编排启动：

```powershell
docker compose up -d --build
```

已有环境如果通过 `docker-compose.local.yml` 配置模型和存储，更新时继续加载该文件：

```powershell
docker compose -f docker-compose.yml -f docker-compose.local.yml up -d --build
```

服务启动后，从访问入口表打开 Vue 3 聊天页。语音与图片所需的模型配置见下方「地址与模型配置」。

### Windows 本地开发

准备 JDK 8、Maven 3.6+ 和 MySQL 8，按本机情况配置 `local-env.bat`。全套业务还需要启动 Redis、MongoDB、Elasticsearch 和 Nacos。

| 操作 | 脚本 |
| --- | --- |
| 导入示例库 | `init-db.bat`，仅用于准备新开发库 |
| 发布中间件与服务配置 | 先运行 `start-middleware.bat`，再运行 `init-nacos.bat` |
| 构建 Java 模块 | `build.bat` |
| 启动业务服务与网关 | `start-all.bat`，也会启动旧版内置 Agent |
| 启动用户端与运营后台 | `start-website.bat` |
| 停止本地中间件 | `stop-middleware.bat` |

两个站点默认从 `src/main/webapp` 读取静态资源，开发时改完页面可直接刷新。Docker 编排也将页面目录挂载到了站点容器。需要把页面和 JAR 一起分发时，可用 `mvn -Pbundle package` 打包。参见 [本地中间件与微服务启动](docs/本地中间件与微服务启动.md) 和 [站点打包与启动方式](docs/启动方式改造说明.md)。

## 近期改动

| 范围 | 改动 |
| --- | --- |
| 旅游前台 | 首页与搜索结果页复用多模态搜索栏 |
| 搜索栏 | 白色大圆角布局，左侧加号用于上传，右侧放置语音与图片按钮，三个按钮统一尺寸并垂直居中 |
| 运营后台 | 统一 Layui 风格，涵盖登录、工作台、侧栏导航、内容表格、表单和维护页面 |
| AI 助手 | 支持语音转文字，以及上传或粘贴截图后由视觉模型识别，再进入问答流程 |
| 数据与搜索 | 后台可将已有目的地、攻略、游记和用户数据同步到 Elasticsearch。首页图片加载失败时使用占位图 |
| 部署 | 两个站点支持可执行 JAR 和 Docker 运行。独立 AI 平台复用旅游网关接入现有业务 |

## AI 助手与多模态搜索

### 旅游站内搜索与 AI 问答

| 使用场景 | 操作 | 结果 |
| --- | --- | --- |
| 文字搜索 | 在首页或结果页的搜索栏输入文字并按回车 | 站内搜索，保留当前的全部、目的地、攻略、游记或用户分类 |
| 语音搜索 | 点击麦克风并说出关键词 | 识别结束后自动搜索 |
| 图片搜索 | 点击加号或图片图标上传，也可粘贴截图或把图片拖入搜索框 | 视觉模型提取关键词，站点用识别出的查询词检索 |
| 旅游助手问答 | 打开独立 AI 助手，输入文字、使用麦克风或发送截图 | 截图可单独发送，也可附带问题。Agent 根据识别结果检索资料、调用工具并回答 |

图片支持 PNG、JPEG、WebP，单张上限 10 MB。搜索栏会显示预览与识别进度，支持取消，失败后可移除图片或重试。聊天会话保留识别文字与问答，原图在本次对话页面中展示。

### 地址与模型配置

- **站点接入**默认使用当前网页的协议、主机名和 `8080` 端口。独立 AI 平台另有域名或端口时，在页面模板中设置 `<meta name="ai-agent-base" content="https://你的-agent-地址">`。语音和图片工具通过 `/ui/search-tools.js` 与 `/ui/input-tools.css` 加载。
- **图片识别**由独立 AI 平台处理。视觉服务可通过 `AI_VISION_BASE_URL`、`AI_VISION_MODEL` 和 `AI_VISION_API_KEY` 配置，开关为 `AI_VISION_ENABLED`。模型端点需要接受图片输入。
- **语音输入**优先使用已配置的服务端转写，可配置 `SPEECH_BASE_URL`、`SPEECH_MODEL` 和 `SPEECH_API_KEY`。未配置时依赖浏览器语音识别。请在 localhost 或 HTTPS 页面使用支持该能力的浏览器并授权麦克风。

常用联调接口为 `GET /ai/input/capabilities`（查看语音与视觉能力）、`POST /ai/input/image`（提取图片关键词）、`POST /ai/input/transcribe`（语音转写）和 `POST /ai/chat/stream`（SSE 问答）。模型密钥保存在 AI 服务侧的本地配置中。

### 旧版内置 Agent

仓库中的 `trip-ai-agent-8060` 仍可通过 `start-ai.bat` 启动，`start-ai-doc.bat` 用于 `8063` 端口的文档知识库。旧版支持 Agent、MCP、RAG 与 SSE 流式回答，相关接口与网关路由见 [旧版 Agent / MCP / RAG](docs/AI-AGENT-MCP-RAG.md)。

## 后台与权限

运营后台可管理目的地、攻略、游记与评论，支持个人设置和密码修改。管理员可管理用户、广告和系统功能。权限通过前端菜单、网关 `GatewayAuthFilter` 和业务服务 `AdminGuard` 三层控制。

| 初始化示例账号 | 示例密码 | 等级 | 角色 |
| --- | --- | --- | --- |
| `15111111111` | `1111` | `1000` | 管理员，可执行数据初始化 |
| `13700000002` | `1111` | `11` | 运营，可维护内容和评论 |
| `13700000001` | `1111` | `0` | 普通用户，可使用个人设置 |

后台以 `level >= 1000` 判定管理员，以 `level >= 11` 判定运营权限。账号以当前数据库记录为准。已有库的密码可能与初始化示例不同，详情见 [登录与测试账号](docs/登录与测试账号.md)。

## 常见问题

| 现象 | 优先检查 |
| --- | --- |
| 原有数据加载不出来 | 确认当前实例连接的 MySQL 库、数据卷和 Nacos 配置。Docker 宿主机连 MySQL 默认用 `3307`，容器内通过服务名 `mysql` 使用 `3306` |
| 数据库有数据，站内搜索为空 | 先确认搜索服务和 Elasticsearch 可用。再用管理员账号打开后台「数据初始化」，通过网关 `POST /search/dataInit` 同步索引。保留原库和数据卷 |
| 旅游助手或图片识别不可用 | 检查 `ai-agent-platform` 是否运行、页面访问的 Agent 地址，以及 `/ai/input/capabilities` 返回的视觉能力 |
| 点击麦克风没有结果 | 确认站点使用 localhost 或 HTTPS，浏览器已授权麦克风，并且浏览器语音识别或服务端转写至少有一项可用 |
| 端口已被占用 | Docker 部署可调整 Compose 的宿主机映射。本地 JAR 可通过 `--server.port` 修改监听端口，并同步调整访问地址 |
| Windows 构建提示 `Unable to rename ... .jar` | 停止占用该 JAR 的 Java 进程后再构建 |

## 专项文档

| 分类 | 文档 |
| --- | --- |
| 部署与开发 | [Docker 全栈部署](docs/Docker全栈部署.md) · [本地启动](docs/本地中间件与微服务启动.md) · [启动方式改造](docs/启动方式改造说明.md) |
| 账号与运营 | [登录与测试账号](docs/登录与测试账号.md) · [评论管理](docs/评论管理.md) · [评论功能](docs/评论功能增强.md) |
| AI 与知识库 | [旧版 Agent / MCP / RAG](docs/AI-AGENT-MCP-RAG.md) · [文档知识库](docs/文档知识库.md) · [联网搜索](docs/联网搜索.md) · [OTA 运维助手](docs/OTA运维助手.md) |
| 外部服务 | [七牛云上传配置](docs/七牛云上传配置.md) |
