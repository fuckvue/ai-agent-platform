# AI 智能体平台

[![build](https://github.com/fuckvue/ai-agent-platform/actions/workflows/build.yml/badge.svg)](https://github.com/fuckvue/ai-agent-platform/actions/workflows/build.yml)
![JDK 17](https://img.shields.io/badge/JDK-17-blue)
![Spring Boot 3](https://img.shields.io/badge/Spring%20Boot-3-brightgreen)
![Vue 3](https://img.shields.io/badge/Vue-3-42b883)

Java 主服务 + Python 编排子服务的 AI Agent 平台。提供对话、工具调用、MCP、SSE、文档知识库检索、语音转写和图片问答能力。默认使用 H2 演示数据，也可配置 MySQL、Redis 和兼容 OpenAI 的模型服务。

![平台界面](docs/screenshot.png)

## 目录

- [项目架构](#项目架构)
- [主要功能](#主要功能)
- [三大中台 Dashboard](#三大中台-dashboard)
- [快速开始](#快速开始)
- [Docker 部署](#docker-部署)
- [文档导航](#文档导航)
- [开发与验证](#开发与验证)

## 项目架构

```mermaid
flowchart LR
    Browser[Vue 3 浏览器界面] --> Java[Java 17 · Spring Boot 3 主服务]
    Java --> AI[Spring AI · 模型接入]
    Java --> Tools[工具治理 · 知识库 RAG · MCP · SSE]
    Java -->|HTTP| Py[Python · LangGraph 编排服务]
    Py -->|HTTP 调用| Java
    Py --> Checkpoint[(SQLite checkpoint)]
    Java --> Store[(H2 / MySQL · Redis 可选)]
```

Java 服务负责模型接入、工具执行与权限治理、知识库检索、MCP 接口和流式聊天。Python LangGraph 服务负责状态图编排、子任务并行和 checkpoint，并通过 HTTP 调用 Java Agent。

## 主要功能

- **Agent 对话**：工具调用、会话管理、SSE 流式回答、联网搜索和规则引擎降级。
- **文档知识库**：导入 PDF、Word 等文档，解析分块并建立索引，在聊天中检索引用。上传和检索应使用对应的文档领域配置。
- **语音输入**：浏览器录音并调用配置的语音识别服务，将转写文本带入对话。
- **图片问答**：上传或粘贴截图，将图片发送给视觉模型分析并回答。图片发出后会清除待发送预览和相关输入提示。
- **MCP 与治理**：提供 MCP 接入、工具权限、租户隔离、写操作审批、会话与调用记录。
- **三大中台观测**：统一展示数据中台、评测中台和安全风控中台的健康状态、指标和异常。
- **Agent 问答输入框**：采用 DeepSeek 风格的圆角输入面板，将联网搜索、图片附件、语音输入、截图识别和发送操作整合在输入区底栏。支持 Enter 发送、Shift+Enter 换行，并在发送图片后清除待发送预览。统一工作台 `/ui/` 与兼容入口 `/ai/` 使用一致的输入体验。
- **前端工作台**：Vue 3 聊天、知识库、工具统计与三大中台观测在统一界面内切换，采用协调的浅色主题并适配窄屏布局。

图片和语音能力需要配置相应的视觉模型或语音服务凭据。知识库文件、会话等数据使用何种持久化方式，取决于当前数据库配置。默认 H2 内存数据库在进程退出后不会保留导入数据。

## 三大中台 Dashboard

构建前端后访问 [`/ui/dashboard.html`](http://localhost:8080/ui/dashboard.html)，或从对话页左侧的“中台观测”进入。Dashboard 通过 `/ai/dashboard/summary` 复用项目现有组件，按租户和时间窗口展示三类状态。

| 中台 | 复用的现有能力 | 观测内容 |
| --- | --- | --- |
| 数据中台 | 知识库导入、RAG、工具指标 | 文档数、字符量、索引切块、向量模型、工具成功率和耗时 |
| 评测中台 | `eval/golden-set.jsonl`、`EvalService`、用户反馈 | 样本数、关键词命中率、工具命中率、平均耗时、点赞/点踩和最近一次评测 |
| 安全风控中台 | `InputGuard`、`OutputGuard`、内容审核、`ToolPolicy`、审批和租户隔离 | 护栏开关、审核分类、待审批数量、默认角色、重试和超时策略 |

Dashboard 汇总现有业务指标，并提供回归评测触发入口。评测记录写入当前配置的 H2 或 MySQL 数据库，按租户和领域查询，重启后仍可查看。主要接口包括 `GET /ai/dashboard/summary?hours=24`、`POST /ai/eval/run` 和 `GET /ai/eval/history?limit=10`。

## 快速开始

环境要求为 JDK 17、Maven 3.8+、Node.js 22+。配置 `DEEPSEEK_API_KEY` 可启用模型回答，不配置时服务可使用规则引擎降级模式。

```bash
# 构建 Vue 前端
cd frontend
npm ci
npm run build
cd ..

# 构建 Java 服务
mvn clean package

# 启动
java -jar target/ai-agent-platform.jar
```

访问 [http://localhost:8080/](http://localhost:8080/)。中台 Dashboard 为 `/ui/dashboard.html`，知识库管理页面为 `/ai/kb.html`，工具统计页面为 `/ai/stats.html`。

需要跨重启保存知识库与会话时，可按环境启用 MySQL 和 Redis。文档领域、数据库初始化和模型配置步骤见[快速开始指南](docs/快速开始.md)。

## Docker 部署

Dockerfile 使用 Node 22、Maven + JDK 17 构建前端与 Java 应用，并以 JDK 17 JRE 运行。构建镜像：

```bash
docker build -t ai-agent-platform:local .
```

本次已验证镜像构建、容器启动、Dashboard 静态页访问、三类中台摘要接口及回归评测记录写入和读取。仓库的 `docker-compose.yml` 同时编排 Java 和 LangGraph 服务，要求预先准备 Compose 中声明的 `trip-cloud_default` 外部网络。按需配置模型、视觉和语音服务环境变量。部署命令、国内镜像与 Maven 下载问题见 [Docker 部署指南](docs/Docker部署与国内网络.md)。

## 文档导航

| 主题 | 文档 |
| --- | --- |
| 安装、启动、入口和常见问题 | [快速开始](docs/快速开始.md) |
| Docker 构建、部署和国内网络 | [Docker 部署与国内网络](docs/Docker部署与国内网络.md) |
| 文档导入、解析和检索说明 | [知识库导入](docs/知识库导入.md) |
| 租户隔离、审批链路与升级步骤 | [P0 升级指南](docs/P0升级.md) |
| 外网演示与访问保护 | [公网部署](docs/公网部署.md) |
| 微信渠道接入 | [微信接入](docs/微信接入.md) |
| 集成联调记录 | [联调记录](docs/联调记录.md) |
| Python LangGraph 与 Java 适配示例 | [agent-adapters 说明](agent-adapters/README.md) |

## 开发与验证

```bash
# Java 测试
mvn test

# 前端生产构建
cd frontend
npm ci
npm run build
```

Docker 镜像构建验证：

```bash
docker build -t ai-agent-platform:local .
```

核心聚合接口为 `GET /ai/dashboard/summary?hours=24`，请求头可带 `X-Tenant-Id` 切换租户。更多接口和运行参数可从 `src/main/resources/application*.yml`、`docker-compose.yml` 与专题文档中查看。提交代码前请勿将真实 API Key、访问码或其他凭据写入仓库。
