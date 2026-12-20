# AI 智能体平台

[![build](https://github.com/fuckvue/ai-agent-platform/actions/workflows/build.yml/badge.svg)](https://github.com/fuckvue/ai-agent-platform/actions/workflows/build.yml)
![JDK 17](https://img.shields.io/badge/JDK-17-blue)
![Spring Boot 3](https://img.shields.io/badge/Spring%20Boot-3-brightgreen)
![Vue 3](https://img.shields.io/badge/Vue-3-42b883)
![Python 3.12](https://img.shields.io/badge/Python-3.12-blue)

采用 **Java 主服务 + Python 编排子服务** 的智能体应用。Java 主服务基于 Spring Boot 3、Spring AI，提供模型接入、Agent 工具、文档 RAG、权限治理和 SSE 对话。Python 子服务基于 LangGraph，提供任务拆解、并行 Agent 调用和 SQLite checkpoint。Vue 3 工作台统一承载智能体问答、知识库、工具统计与中台观测。

## 界面预览

![AI Agent Studio 对话工作台](docs/screenshot.png)

工作台使用浅色主题和圆角问答输入面板。输入框底栏整合联网搜索、图片附件、语音输入、截图识别与发送操作。页面适配窄屏，知识库、工具统计和中台观测可在工作台内切换。

## 目录

- [项目架构](#项目架构)
- [功能与界面](#功能与界面)
- [中台观测](#中台观测)
- [项目结构](#项目结构)
- [快速开始](#快速开始)
- [Docker 部署](#docker-部署)
- [配置参考](#配置参考)
- [开发与测试](#开发与测试)
- [相关文档](#相关文档)

## 项目架构

```mermaid
flowchart LR
    User[用户浏览器] --> UI[Vue 3 工作台]
    UI -->|HTTP / SSE| Java[Java 17 · Spring Boot 3]
    Java --> SpringAI[Spring AI · 模型接入]
    Java --> Agent[Agent ReAct 循环与工具治理]
    Java --> RAG[文档解析 · RAG 检索]
    Java --> Guard[权限 · 风控 · 审批]
    Java --> Data[(H2 / MySQL)]
    Java -. 会话缓存 .-> Redis[(Redis 可选)]
    Java -->|HTTP| Graph[Python · FastAPI + LangGraph]
    Graph --> Plan[plan · 任务拆解]
    Plan --> Worker[worker · 并行调用 Java Agent]
    Worker --> Java
    Worker --> Merge[merge · 汇总回答]
    Graph --> Checkpoint[(SQLite checkpoint)]
    Agent --> OTA[OTA / 旅游业务接口]
```

| 服务 | 技术 | 主要职责 |
| --- | --- | --- |
| Java 主服务 | Java 17、Spring Boot 3、Spring AI | 模型调用、Agent 工具、SSE 问答、知识库检索、图片分析、语音转写、租户与权限治理、评测和健康接口 |
| Python 编排服务 | Python 3.12、FastAPI、LangGraph | 将复杂请求拆分为子问题，并行调用 Java Agent，再汇总结果；通过 SQLite 保存图状态 checkpoint |
| Web 工作台 | Vue 3、Vite | 智能体对话、文档知识库、工具统计与管理观测页面 |
| 数据和外部服务 | H2 或 MySQL、Redis 可选、业务 HTTP 接口 | 保存配置与业务记录；为会话缓存和 OTA / 旅游业务集成提供支撑 |

普通问答可直接使用 Java Agent。需要图编排的任务通过 `/ai/orchestration` 转发到 Python 服务。Python 子 Agent 再通过 HTTP 调用 Java `/ai/chat`，由 Java 执行现有工具与知识检索。

## 功能与界面

- **智能体问答**：工具调用、联网搜索、会话消息、流式回答和规则引擎降级。输入框支持 Enter 发送、Shift+Enter 换行。
- **图片与语音**：可粘贴、拖入或选择截图发送给视觉模型分析；可录音并使用浏览器或配置的语音服务转写。图片发出后会清除待发送预览。
- **文档知识库**：导入 PDF、Word、文本等支持格式，抽取内容并建立分块索引，在对话中检索文档内容。知识库操作位于工作台内。
- **Agent 工具与治理**：按租户和角色管理工具，支持风险检查、写操作审批、用户反馈、调用统计与回归评测。
- **统一工作台**：Vue 3 页面以左侧导航切换对话、知识库和工具统计。管理员或运营角色可从同一工作台进入中台观测。
- **兼容页面入口**：`/ai/kb.html` 和 `/ai/stats.html` 会转到工作台中的知识库和工具统计视图。
- **MCP 与集成**：提供 MCP 接口、MCP SSE 和微信服务号接入能力。

### 页面入口

| 页面 | 地址 | 说明 |
| --- | --- | --- |
| 工作台 | `http://localhost:8080/` 或 `/ui/` | Vue 3 对话、知识库、工具统计与中台导航 |
| Agent 对话 | `/ui/#chat` | 流式问答、联网搜索、截图和语音输入 |
| 知识库 | `/ui/#knowledge` | 文档导入、列表和知识库管理 |
| 工具统计 | `/ui/#stats` | Agent 工具调用统计 |
| 中台观测 | `/ui/#dashboard` | 管理员和运营角色可见 |
| 旧版兼容入口 | `/ai/` | 转入统一工作台 |
| Python 编排健康 | `http://localhost:8090/health` | Compose 中 LangGraph 服务健康检查 |

## 中台观测

中台观测在工作台内显示数据中台、评测中台和安全风控中台的指标，并从 Java 服务现有能力汇总数据。管理员和运营人员可以看到导航入口。

| 中台 | 复用能力 | 主要观测内容 |
| --- | --- | --- |
| 数据中台 | 文档知识库、RAG、工具调用记录 | 文档数量与字符量、索引切块、向量模型、工具成功率与耗时 |
| 评测中台 | Golden Set、`EvalService`、用户反馈 | 样本数、关键词与工具命中率、平均耗时、点赞反馈、评测历史 |
| 安全风控中台 | `InputGuard`、`OutputGuard`、内容审核、`ToolPolicy`、审批和租户隔离 | 护栏配置、审核分类、待审批数、角色策略和执行状态 |

常用接口：

| 方法与路径 | 用途 |
| --- | --- |
| `GET /ai/dashboard/summary?hours=24` | 读取三大中台摘要与时间窗口指标 |
| `POST /ai/eval/run` | 运行回归评测 |
| `GET /ai/eval/history?limit=10` | 查询评测历史 |
| `GET /actuator/health` | Spring Boot 服务健康检查 |
| `GET /ai/health` | Agent 平台状态 |

评测历史写入当前配置的数据库，并按租户和领域查询。接口请求可通过 `X-Tenant-Id` 指定租户。

## 项目结构

```text
.
├── frontend/                        # Vue 3 工作台与 Vite 构建配置
│   └── src/
│       ├── App.vue                  # 工作台布局、Agent 对话和入口导航
│       ├── dashboard/               # 三大中台观测页面
│       ├── views/                   # 知识库与工具统计页面
│       ├── input-tools.js           # 图片、截图和语音输入交互
│       └── style.css                # 工作台和问答输入区主题
├── src/main/java/com/kawa/ai/       # Java Agent、工具、治理和 HTTP 接口
├── src/main/resources/              # Spring 配置、SQL 初始化和兼容静态入口
├── agent-adapters/python-graph/     # FastAPI + LangGraph 编排服务
├── docs/                            # 快速开始、部署及专项说明
├── Dockerfile                       # Vue、Java 多阶段镜像构建
├── docker-compose.yml               # Java 主服务和 Python 编排服务
└── pom.xml                          # Java 与 Spring Boot 构建配置
```

## 快速开始

### 环境要求

- JDK 17
- Maven 3.8 或更新版本
- Node.js 22 或更新版本
- Python 3.12 仅在直接启动 LangGraph 服务时需要

### 启动 Java Agent 和 Vue 工作台

默认 H2 数据库适用于本地体验。未设置模型 Key 时，Agent 会按当前配置使用规则引擎降级。

```bash
cd frontend
npm ci
npm run build
cd ..

mvn clean package
java -jar target/ai-agent-platform.jar
```

打开 `http://localhost:8080/`。开发前端可在另一个终端运行：

```bash
cd frontend
npm run dev
```

### 启动 Python LangGraph 服务

普通 Java Agent 问答不依赖 Python 服务。使用 LangGraph 编排时，先启动 Java 主服务，再运行 Python 子服务。

```bash
cd agent-adapters/python-graph
python -m venv .venv
source .venv/bin/activate
pip install -r requirements.txt
export JAVA_AGENT_URL=http://127.0.0.1:8080/ai/chat
export DEEPSEEK_API_KEY=your-model-api-key
uvicorn api:app --host 0.0.0.0 --port 8090
```

Windows PowerShell 中，把虚拟环境和环境变量设置替换为：

```powershell
cd agent-adapters/python-graph
py -3 -m venv .venv
.\.venv\Scripts\Activate.ps1
pip install -r requirements.txt
$env:JAVA_AGENT_URL = "http://127.0.0.1:8080/ai/chat"
$env:DEEPSEEK_API_KEY = "your-model-api-key"
uvicorn api:app --host 0.0.0.0 --port 8090
```

Java 编排入口接受 `question` 和可选 `threadId`：

```bash
curl -X POST http://localhost:8080/ai/orchestration \
  -H "Content-Type: application/json" \
  -d '{"question":"排查 E1041，并查询车辆当前版本","threadId":"demo-thread"}'
```

Python 服务的 checkpoint 路径由 `LANGGRAPH_CHECKPOINT_PATH` 指定。

## Docker 部署

### 仅构建 Java 服务镜像

```bash
docker build -t ai-agent-platform:local .
docker run --rm -p 8080:8080 -e DEEPSEEK_API_KEY=your-model-api-key ai-agent-platform:local
```

仅启动 Java 镜像可使用 Vue 工作台和 Java Agent。需要跨重启保留数据时，配置持久化数据库和数据卷。

### 使用 Compose 启动 Java 与 LangGraph

仓库 Compose 文件中的 `trip-cloud_default` 是预先存在的外部网络。若已有同名业务网络，直接使用；本地需要时可先创建：

```bash
docker network create trip-cloud_default
```

将模型密钥配置为当前终端环境变量，再构建并启动：

```bash
# macOS / Linux
export DEEPSEEK_API_KEY=your-model-api-key
docker compose up --build -d
```

```powershell
# Windows PowerShell
$env:DEEPSEEK_API_KEY = "your-model-api-key"
docker compose up --build -d
```

查看运行状态和日志：

```bash
docker compose ps
docker compose logs -f ai-agent-platform langgraph
```

Java 服务映射到宿主机 `8080` 端口；LangGraph 服务仅在 Compose 网络中暴露 `8090`。checkpoint 数据保存在 Compose 命名卷中。若要接入图中列出的 OTA、旅游及缓存服务，需将 Compose 服务加入相应业务网络并提供对应后端。

## 配置参考

通过操作系统环境变量提供配置。不要把 Key、访问码、数据库密码等凭据提交到仓库。

| 环境变量 | 用途 |
| --- | --- |
| `DEEPSEEK_API_KEY` | OpenAI 兼容模型服务密钥 |
| `LLM_MODEL` | 对话与 LangGraph 使用的模型名称 |
| `AI_VISION_API_KEY` | 视觉模型密钥 |
| `AI_VISION_BASE_URL` | 视觉模型 API 地址 |
| `AI_VISION_MODEL` | 视觉模型名称 |
| `SPEECH_BASE_URL` | OpenAI 兼容语音转写服务地址 |
| `SPEECH_API_KEY` | 语音服务密钥 |
| `SPEECH_MODEL` | 语音转写模型名称 |
| `JAVA_AGENT_URL` | LangGraph 调用的 Java Agent 地址 |
| `AI_ACCESS_CODE` | LangGraph 调用 Java Agent 时使用的访问码 |
| `LANGGRAPH_CHECKPOINT_PATH` | LangGraph SQLite checkpoint 文件位置 |
| `SPRING_PROFILES_ACTIVE=mysql` | 启用 MySQL 持久化配置 |
| `DB_HOST`、`DB_PORT`、`DB_NAME`、`DB_USER`、`DB_PASSWORD` | MySQL 连接参数 |
| `REDIS_HOST`、`REDIS_PORT`、`REDIS_PASSWORD` | 可选 Redis 会话连接参数 |
| `LANGGRAPH_BASE_URL` | Java 主服务连接的 LangGraph 地址 |

H2 是独立运行的默认数据库，内存模式下重启会清空数据。MySQL 生产配置、知识库导入、访问保护与网络要求见专题文档。

## 开发与测试

```bash
# 前端生产构建
cd frontend
npm ci
npm run build
cd ..

# Java 单元与集成测试
mvn test

# Docker 多阶段镜像构建
docker build -t ai-agent-platform:local .
```

Docker Compose 配置含外部网络依赖，运行 `docker compose up --build -d` 前请确认 `trip-cloud_default` 已存在。Actuator 健康检查地址为 `/actuator/health`。

## 相关文档

| 文档 | 内容 |
| --- | --- |
| [快速开始](docs/快速开始.md) | Java 启动模式、入口和常见问题 |
| [Docker 部署与国内网络](docs/Docker部署与国内网络.md) | Docker 构建、镜像和 Maven 下载排障 |
| [知识库导入](docs/知识库导入.md) | 文档、网页导入和检索说明 |
| [P0 升级指南](docs/P0升级.md) | 租户隔离、审批链路与升级步骤 |
| [公网部署](docs/公网部署.md) | 访问保护和演示环境配置 |
| [微信接入](docs/微信接入.md) | 微信公众号接入说明 |
| [联调记录](docs/联调记录.md) | 项目联调与验证记录 |
| [LangGraph 编排源码](agent-adapters/python-graph/) | Python 状态图、HTTP API 和 checkpoint 实现 |
