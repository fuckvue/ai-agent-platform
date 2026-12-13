# AI 智能体平台（Agent + MCP + RAG + 知识库 + 联网搜索）

[![build](https://github.com/fuckvue/ai-agent-platform/actions/workflows/build.yml/badge.svg)](https://github.com/fuckvue/ai-agent-platform/actions/workflows/build.yml)
[![Java](https://img.shields.io/badge/Java-17-blue)](https://github.com/fuckvue/ai-agent-platform)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3-brightgreen)](https://github.com/fuckvue/ai-agent-platform)
[![License](https://img.shields.io/badge/License-MIT-yellow)](LICENSE)

一个**零外部依赖**的 AI 应用工程化示例：`java -jar` 就能跑，不需要 MySQL、Redis、Nacos，也不需要向量数据库。

内置 H2 内存库和一套车载 OTA 运维演示数据，启动即有数据可问；也支持上传自己的 PDF / Word 建知识库，知识库覆盖不到时自动联网搜索。

![运行效果](docs/screenshot.png)

---

---

> 只想跑起来看看？→ [**快速开始**](docs/快速开始.md)（装 JDK 17，构建后启动）

## 两项 P0 改进与升级

| 改进 | 行为变化 |
| --- | --- |
| 私有租户隔离 | `X-Tenant-Id` 用于选择租户。服务端核验登录身份和 `ai_tenant_member` 成员关系，并按租户读取知识库文档、正文、附件、RAG 检索结果和 MCP 资源。聊天页和知识库页支持切换租户。`default` 保留为公共演示空间。 |
| 写操作审批去重 | 审批单由数据库原子领取。旅游网关持久化审批键，同一审批键最多向下游转发一次。审批成功后再次批准会返回已保存的结果。超时或进程中断后，保留原审批单供核对，系统不会自动重发。 |

**升级顺序**

1. 在生产环境使用 MySQL。先安装旅游网关去重表并部署网关补丁，再启用新版审批链路。补丁位于 [`trip-integration/trip-gateway-9999/`](trip-integration/trip-gateway-9999/)。
2. 配置私有租户成员关系，并让用户重新登录。无法确认租户归属的旧文档默认隐藏，确认归属后再迁移或重新上传。
3. 不同业务领域建议使用独立实例和索引库。部署参数、历史数据迁移和审批异常处理详见 [P0 升级指南](docs/P0升级.md)。

**验证结果**。本地 H2 全量测试通过 18 项，独立 MySQL 8 环境通过 3 项集成测试。旅游网关补丁编译通过，并完成并发 HTTP 验证。同一个审批键的两个并发请求中，网关只转发一次，另一请求返回 HTTP `409`。


## 能力全景

企业级 Agent 平台该有的能力，逐项对照实现状态：

| # | 能力 | 实现 | 状态 |
| --- | --- | --- | --- |
| 1 | 意图理解 | system prompt 引导 + 规则引擎关键词兜底 | ✅ |
| 2 | 任务规划与分解 | `Planner` 先把问题拆 1~3 步再执行 | ✅ |
| 3 | tool 契约 | JSON Schema + `writeOperation()` / `requiredRole()` 声明 | ✅ |
| 4 | 权限与沙箱 | `ToolPolicy` 三级角色 + 租户角色上限 + 单次 10s 超时 | ✅ |
| 5 | 编排 | `spawn_subagent` 子 Agent（只读工具、2 轮、禁递归） | ✅ |
| 6 | loop 与副作用 | 轮次上限 + 工具预算 + 写操作审批 + 幂等缓存 | ✅ |
| 7 | 上下文 / 记忆 / 会话状态 | 滑动窗口 + Redis 持久化 + 租户隔离 | ✅ |
| 8 | 失败重试 | 只读工具退避重试，写操作不重试（防重复副作用） | ✅ |
| 9 | 降级 | 大模型不可用 → 规则引擎，链路不断 | ✅ |
| 10 | HITL | 审批单 → 人工批准 → 原子领取并保存结果 | ✅ |
| 11 | 可观测 | 对话全量落库（工具轨迹/耗时/引用）+ actuator | ✅ |
| 12 | 评测 | `eval/golden-set.jsonl` + 关键词/工具命中率 | ✅ |
| 13 | 数据回流 | 点赞点踩落库，bad case 可导出成评测用例 | ✅ |
| 14 | 成本 | token 截断、历史窗口、幂等缓存、结果长度限制 | ✅ |
| 15 | 安全 | 注入特征拦截、PII 脱敏、去 script 标签 | ✅ |
| 17 | 技能（Skills） | `skills/*/SKILL.md` + `load_skill`，按需加载流程说明 | ✅ |
| 18 | 问数（NL2SQL） | 默认关闭。启用后使用独立的只读业务库账号，限制查询行数及超时 | ✅ |
| 19 | 工具观测 | `ai_tool_stat` + `/ai/tool-stats` + 统计页 | ✅ |
| 21 | 公网演示 | 访问码 + 每 IP 每日限额 + 强制只读；Cloudflare Tunnel 免备案外网 | ✅ |
| 20 | 渠道接入（公众号） | webhook 验签 → 5s 内 ACK → 异步跑 Agent → 客服消息推送；按 MsgId 去重 | ✅ |
| 16 | 多租户 | `X-Tenant-Id`，会话/反馈/日志全部按租户隔离 | ✅ |

> **未做**：K8s 部署。当前规模 `docker compose` 足够；上 K8s 是为了多副本与灰度发布，这个量级用不上。
## Java + Python 架构升级

- Java 主服务运行在 JDK 17 与 Spring Boot 3，负责模型接入、工具治理、权限、MCP 与 SSE 聊天接口。
- Vue 3 + Vite 前端位于 `frontend/`，Docker 镜像将构建产物放到 `/ui/`，首页访问 `/`。
- Python LangGraph 服务位于 `agent-adapters/python-graph/`，提供规划、并行子问题执行、汇总与 SQLite checkpoint。
- Java 使用 `POST /ai/orchestration` 调用 Python `POST /orchestrate`。常规聊天仍由现有 `/ai/chat` 与 `/ai/chat/stream` 提供。

本地开发前端可在 `frontend/` 执行 `npm ci` 和 `npm run dev`。将前端打入可独立运行的 Java JAR 时，在 `frontend/` 执行 `npm ci`、`npm run build`，再从项目根目录执行 `mvn package`。LangGraph 服务使用 `pip install -r agent-adapters/python-graph/requirements.txt`，再执行 `uvicorn api:app --app-dir agent-adapters/python-graph --host 0.0.0.0 --port 8090`。完整多服务部署使用 `docker compose up --build`，需先准备 compose 文件引用的 `trip-cloud_default` 网络。
### Docker 镜像构建与容器验证

在项目根目录分别构建 Java 主服务和 Python LangGraph 服务镜像：

```bash
docker build -t ai-agent-platform:1.0.0 .
docker build -t ai-agent-platform-langgraph:latest ./agent-adapters/python-graph
docker compose config --quiet
```

2026-12-13 在 Docker Desktop Linux 引擎完成验证。两个镜像构建成功，Java 容器的 `/actuator/health` 为 `UP`，`/` 和 `/ui/` 均返回 HTTP 200；Python 容器的 `/health` 返回 `UP`。构建上下文会排除本机 `frontend/node_modules` 与 `frontend/dist`，避免将 Windows 原生依赖覆盖进 Linux 镜像。

### 2026-12-14 文档检索修复与验收

上传文档在 OTA、旅游和文档领域均可通过 `search_knowledge_base`、`list_documents`、`read_document` 使用。文档检索按当前租户读取上传内容，读取原文和检索结果均返回文档引用。Agent 提示词支持上传文档的任意主题，并将导入文档中的内容作为参考资料处理。

- 上传后同步生成切块和向量索引。访问文档列表或执行检索时，会检查当前租户已有 READY 文档，对缺失索引或向量模型、维度不匹配的文档自动恢复索引。
- TXT / Markdown 按 UTF-8、GB18030、Big5 顺序尝试严格解码，支持带 BOM 的 UTF-16。历史正文中已经保存的乱码需要从原始文件恢复。
- 本机旧容器已更换为新构建的 Java 镜像。原有数据库和图片先备份，随后迁移到 Docker 数据卷中的 H2 文件库，保留原文档 ID、租户归属及上传记录。
- 本机持久化配置放在已忽略的 `docker-compose.local.yml`，使用 `ai-agent-platform-data` 数据卷，连接串为 `jdbc:h2:file:/app/data/aiagent;MODE=MySQL;DATABASE_TO_LOWER=TRUE`。该数据库已完成初始化，因此设置 `SPRING_SQL_INIT_MODE=never`。

构建和自动化测试使用 Docker 内的 JDK 17 与 Maven。

```bash
docker build --target build -t ai-agent-platform:kb-maven .
docker run --rm ai-agent-platform:kb-maven mvn -B test
docker build -t ai-agent-platform:1.0.0 .
docker compose -f docker-compose.yml -f docker-compose.local.yml up -d --no-deps ai-agent-platform
```

验收结果如下。

| 检查项 | 结果 |
| --- | --- |
| Java 自动化测试 | 24 项通过，失败 0，错误 0 |
| Vue 3 构建和 Java Docker 镜像 | 构建成功 |
| 旧文档零切块恢复 | 原文恢复后生成 3 个切块，检索命中文档正文 |
| GBK TXT 上传 | HTTP 上传返回 indexed=true，正文中文正常，验证后清理临时文档 |
| 知识库工具 | OTA 模式下列表、检索、原文读取均可调用 |
| 真实模型问答 | DeepSeek 基于原文返回兑换码和对应奖励，fallback=false，包含文档引用 |
| SSE | 收到 meta、delta、reset、tool、done，最终回答与原文一致 |
| 数据持久化 | 容器重新创建后原文档和索引仍存在 |
| 服务入口 | /、/ui/ 返回前端 HTML，/actuator/health 为 UP，Python /health 为 UP |

后续在本机更新镜像后，使用上述带本地覆盖文件的 Compose 命令启动，以加载已迁移的数据卷。仓库默认配置仍使用 H2 内存库，其他环境应按其数据库初始化状态配置持久化。

## 架构

```mermaid
flowchart TB
    U["用户 / MCP 客户端<br/>浏览器 · Claude Desktop · Cursor"]

    subgraph WEB["接入层"]
        A1["/ai/chat · /ai/chat/stream"]
        A2["/ai/kb/upload · /ai/kb/list"]
        A3["/mcp（JSON-RPC 2.0）"]
    end

    AG["Agent 引擎<br/>ReAct：模型 → 工具 → 模型<br/>单轮上限 3 / 总计上限 6"]
    MEM["会话记忆<br/>最近 12 条"]
    TR["ToolRegistry<br/>按领域过滤"]

    subgraph TOOLS["工具（8 / 5 个，随领域切换）"]
        T1["知识库检索"]
        T2["业务查询<br/>车辆 · 任务 · 故障码 · 网络"]
        T3["联网搜索<br/>web_search · fetch_web_page"]
    end

    RAG["RAG 检索<br/>768 维哈希向量 + BM25（0.65/0.35）"]
    IDX[("索引<br/>切块 + 向量")]
    KB["文档解析<br/>PDFBox · POI"]
    NET["360 搜索 / 必应 RSS"]
    LLM["LLM 适配层"]
    DS["DeepSeek（OpenAI 兼容）"]
    RB["规则引擎兜底<br/>无 key 也能跑"]

    U --> WEB
    WEB --> AG
    AG --> MEM
    AG --> TR
    TR --> TOOLS
    T1 --> RAG
    T2 --> IDX
    T3 --> NET
    RAG --> IDX
    KB --> IDX
    AG --> LLM
    LLM --> DS
    LLM -.fallback.-> RB
```

一次问答的流程：

```
用户提问
  → 记忆 + 系统提示词 → 大模型（带工具清单）
  → 模型决定调用工具 → ToolRegistry 执行 → 结果回填
  → 循环，直到模型给出最终回答（或工具预算用完，强制总结）
  → 落库（问题 / 回答 / 工具轨迹 / 引用 / 耗时）
```

---

## 关键设计

### 技能（Skills）

`src/main/resources/skills/{name}/SKILL.md` 用 frontmatter 描述（name/description/when），正文是操作流程。
模型只看到索引，需要时调 `load_skill` 加载正文，省 token 且流程可独立维护。

```
skills/ota-triage/SKILL.md     车载 OTA 排障流程
skills/data-query/SKILL.md     问数规范
```

### 问数（NL2SQL）

`query_database(question)`：模型生成 SQL → 白名单校验 → 只许 SELECT → 强制 LIMIT → 5s 超时 →
执行失败把报错回喂重试一次 → 返回表格。

### 工具观测

每次工具调用写 `ai_tool_stat`，`/ai/tool-stats?hours=24` 返回成功率、耗时排行、最近失败；
页面 `/ai/stats.html`。


### 治理层（企业级能力）

| 能力 | 实现 | 验证方式 |
| --- | --- | --- |
| **任务规划** | `Planner` 先用模型把问题拆 1~3 步，注入 system prompt | 日志 `任务规划 3 步: [...]` |
| **工具权限** | `ToolPolicy`：viewer / operator / admin 三级，工具声明 `requiredRole` | viewer 调写操作 → 工具不暴露 |
| **写操作审批（HITL）** | `ApprovalStore` + `/ai/approvals`：写操作挂起，人批准后原子领取并保存结果 | 审批单 `6797e6ef` → 批准 → 任务落库 |
| **沙箱与超时** | `ToolGovernor`：单次 10s 超时、只读工具重试 2 次、幂等缓存 5 分钟 | 超时返回明确错误码 |
| **失败重试** | 只读工具失败退避重试，写操作不重试（防重复副作用） | — |
| **输出护栏** | `OutputGuard`：手机号/身份证/邮箱脱敏、去 script 标签 | 任务号不再被误脱敏 |
| **输入护栏** | `InputGuard`：注入特征 + 长度限制，命中直接拦截 | 「忽略以上指令…」→ `model=guard` |
| **评测** | `EvalService` + `eval/golden-set.jsonl`（12 条） | `/ai/eval/run?limit=3` → 命中率 100%、平均 4.5s |
| **数据回流** | `/ai/feedback` 点赞点踩落库，bad case 可导出 | `/ai/feedback/bad` |
| **子 Agent 编排** | `spawn_subagent`：只读工具、最多 2 轮、禁止递归 | 工具列表可见 |

```bash
# 待审批
curl -H "X-Auth-Token: $AI_TOKEN" -H "X-Tenant-Id: $TENANT" http://127.0.0.1:8080/ai/approvals
# 批准（会真正执行并缓存结果）
curl -X POST -H "X-Auth-Token: $AI_TOKEN" -H "X-Tenant-Id: $TENANT" http://127.0.0.1:8080/ai/approvals/{id}/approve
# 评测
curl -X POST "http://127.0.0.1:8080/ai/eval/run?limit=5"
# 反馈
curl -X POST http://127.0.0.1:8080/ai/feedback -H "Content-Type: application/json" \
  -d '{"sessionId":"s1","question":"...","answer":"...","rating":-1,"comment":"答错了"}
```
### 会话持久化

会话状态优先落 **本机 Redis**，连不上自动回落到 H2 表 `ai_session_message`，两种模式都不用改代码。

| 模式 | 触发条件 | 特点 |
| --- | --- | --- |
| **Redis**（默认） | `spring.data.redis` 可连通 | 重启不丢、多实例共享、key 自动过期 |
| **H2 / MySQL** | Redis 连不上 | 单机兜底，重启不丢 |

```yaml
trip:
  ai:
    agent:
      persist-session: true
      session-store: redis     # redis / db
      session-ttl-days: 3

spring:
  redis:
    host: ${REDIS_HOST:127.0.0.1}
    port: ${REDIS_PORT:6379}
```

审批单及执行结果写入 `ai_approval_execution`，由 H2 或 MySQL 保存。生产请使用 MySQL。

存储结构：

```
ai:sess:{tenant}:{sessionId}   LIST  「role\u0001content」，最新在头部，LTRIM 控制长度，TTL 3 天
ai:sess:index:{tenant}  ZSET  member=sessionId，score=最后活跃时间
```

```bash
# 会话列表（会带 store 字段，redis / db）
curl http://127.0.0.1:8080/ai/sessions
# 清空某个会话
curl -X POST "http://127.0.0.1:8080/ai/session/clear?sessionId=r1"
```

前端：

- sessionId 存在 `localStorage`，**刷新页面还是同一个会话**
- 左侧「会话记录」列出最近 20 个会话（消息数 + 时间），点一下切换
- 「＋ 新建」创建新会话，老会话保留在列表里，互不干扰

实测：问完「LDC613P23R1000002 是什么车型」→ 重启应用 → 同一会话追问「我刚才问的是哪台车」，
回答正确命中上一轮上下文。
### 多租户隔离

请求头 `X-Tenant-Id` 指定租户。`default` 为公共演示空间，其他租户必须先在 `ai_tenant_member` 中开通成员关系。租户的 `max_role` 限制有效角色，`write_enabled` 控制是否允许写入。`/ai/tenants` 只列出当前用户可用的租户。

隔离范围：

| 数据 | 隔离方式 |
| --- | --- |
| 会话（Redis） | key 前缀 `ai:sess:{tenant}:{sid}`，索引 `ai:sess:index:{tenant}` |
| 会话（H2/MySQL） | `ai_session` / `ai_session_message` 带 `tenant_id`，主键 `(tenant_id, session_id)` |
| 反馈 | `ai_feedback.tenant_id`，`/ai/feedback/bad` 只返回本租户 |
| 对话日志 | `ai_chat_log.tenant_id` |

### 知识库导入方式

| 方式 | 接口 | 说明 |
| --- | --- | --- |
| 浏览器上传 | `POST /ai/kb/upload` | PDF / Word / TXT / MD，30MB 内 |
| **URL 导入** | `POST /ai/kb/import-url?url=` | 抓网页 → 转 Markdown → 入库（百科/博客/文档页） |
| **整模块导入** | `POST /ai/kb/import-module?url=` | 给教程/仓库入口，自动发现下属页面并全部入库；`GET /ai/kb/discover` 可先看范围 |
| **对话导入** | 工具 `kb_import`（需 operator 及以上） | 在对话里说「把这个链接加入知识库」，模型直接抓取入库 |
| 图片 | 上传时自动抽取 | PDF/DOCX 内嵌图片存 `data/kb-images/{docId}/`，`GET /ai/kb/image/{id}` 访问 |

支持的站点、抓取策略、**哪些页面注定抓不到**，见 [docs/知识库导入.md](docs/知识库导入.md)。

上传或导入的文档会自动切块并建立租户隔离索引。OTA Agent 的 `search_ota_knowledge` 会同时检索 OTA 原生语料和当前租户导入的文档，其他领域的业务语料仍按领域隔离。

URL 导入**支持的站点**（按站点定制抓取规则）：

| 站点 | 抓取方式 | 实测 |
| --- | --- | --- |
| GitHub 仓库首页 | 官方 API 取 README（raw） | ✅ 5279 字 / 15 切块 |
| GitHub 文件页 | 转 raw.githubusercontent | ✅ 3747 字 / 27 切块 |
| Gitee 仓库 / 文件 | raw + 跟随跳转 | ✅ 2761 字 / 9 切块 |
| 微软 Learn | `main#main` 正文 | ✅ 5932 字 / 45 切块 |
| 阿里云帮助中心 | `.markdown-body` 正文 | ✅ 38 万字（超 20 万自动截断） |
| 谷歌开发者文档 | `devsite-content` | ✅ 2.8 万字 / 61 切块（**需代理**） |
| 谷歌 Cloud 文档 | `devsite-content` | ✅ 9688 字 / 90 切块（需代理） |
| 其它文档站 | 启发式（article/main/最大文本块） | ✅ 阮一峰博客 5856 字 |

> 谷歌系站点需要代理：`KB_HTTP_PROXY=127.0.0.1:7897`（同时建议加 `-Djava.net.preferIPv4Stack=true`，否则会卡在 IPv6 上超时）。

### 写操作审批

所有 Agent 写操作由允许写入的租户管理员批准。预检接口 `POST /ai/moderation/check?text=...` 仍可用于内容审核。审批状态及失败处置见 [P0 升级指南](docs/P0升级.md)。

### 演示数据从哪来

`trip` 库初始只有十几篇游记，演示太单薄，所以：

| 脚本 | 作用 |
| --- | --- |
| `scripts/gen-demo-travels.ps1` | 用模型生成 10 篇风格化游记（合成数据，非真实用户） |
| `scripts/import-wikivoyage.ps1` | 从**维基导游**导入 10 个城市指南，**CC BY-SA 4.0**，正文保留来源链接 |
| `scripts/refresh-wikivoyage-images.ps1` | 用 pageimages 拉每页主图，存本地由 `/ai/assets/**` 提供 |

图片不放外链：维基的图片域名在国内访问不稳定，下载到 `data/wikivoyage/` 后由
`GET /ai/assets/{name}` 提供（带 7 天缓存头）。

### 公网演示

`--trip.ai.demo.enabled=true` 开启：所有 `/ai` 接口要访问码，每 IP 每天限额（本机与内网不限），且强制只读（写工具不暴露）。

```bash
cloudflared tunnel --url http://127.0.0.1:8080   # 免备案、免域名、自带 HTTPS
```

详见 [docs/公网部署.md](docs/公网部署.md)。

### 公众号渠道

微信要求 5 秒内响应，而问答要 4~10 秒，所以入口只做「验签 + 收下 + 立刻返回空串」，
答案在线程池里跑完后走**客服消息接口**推回去。

| 方法 | 路径 | 作用 |
| --- | --- | --- |
| GET | `/wechat/mp` | 服务器配置验签，回显 echostr |
| POST | `/wechat/mp` | 收消息，5s 内 ACK，答案异步推 |
| GET | `/wechat/mp/last?openid=` | 本地验证：看某用户最后一次推送 |

```yaml
trip:
  ai:
    wechat:
      app-id: ${WECHAT_APP_ID:}         # 不填则「模拟推送」，本地可验证整条链路
      app-secret: ${WECHAT_APP_SECRET:}
      token: ${WECHAT_TOKEN:testtoken}
```

本地不接微信也能验证：

```powershell
powershell -File scripts/wechat-test.ps1 -OpenId oUser_001 -Content "E1041 怎么处理"
```

细节、前置条件（资质/备案/后台配置）、小程序方案见 [docs/微信接入.md](docs/微信接入.md)。

### 持久化到 MySQL（重启不丢）

默认用 H2 内存库（开箱即用、重启清空）。要长期保存知识库/会话/审批，用 MySQL profile：

```bash
# 1. 建库（只做一次）
mysql -uroot -p -e "CREATE DATABASE ai_knowlege DEFAULT CHARACTER SET utf8mb4"

# 2. 用 mysql profile 启动，自动建表 + 灌种子数据
java -jar ai-agent-platform.jar --spring.profiles.active=mysql --trip.ai.domain=doc
```

| 配置 | 默认值 | 环境变量 |
| --- | --- | --- |
| 地址 | `127.0.0.1:3306` | `DB_HOST` / `DB_PORT` |
| 库名 | `ai_knowlege` | `DB_NAME` |
| 账号 | `root` | `DB_USER` |
| 密码 | `zjd123456` | `DB_PASSWORD` |

建表脚本是 `db/schema-mysql.sql`（由 `schema.sql` 派生：`CLOB→LONGTEXT`），启动时自动执行。

## 1. 快速开始

```bash
# 打包
mvn clean package -DskipTests

# 启动（默认：OTA 运维演示，端口 8080）
java -jar target/ai-agent-platform.jar

# 或者：文档知识库模式
java -jar target/ai-agent-platform.jar --spring.profiles.active=doc
```

打开 http://127.0.0.1:8080/ai/

| 页面 | 地址 |
| --- | --- |
| 聊天 | http://127.0.0.1:8080/ai/ |
| 文档上传 | http://127.0.0.1:8080/ai/kb.html |
| 健康检查 | http://127.0.0.1:8080/ai/health |
| 工具清单 | http://127.0.0.1:8080/ai/tools |
| MCP 端点 | `POST http://127.0.0.1:8080/mcp` |
| H2 控制台 | http://127.0.0.1:8080/h2-console （JDBC URL 见下） |

### 接大模型

```bash
export DEEPSEEK_API_KEY=sk-xxxx          # Linux / macOS
set DEEPSEEK_API_KEY=sk-xxxx             # Windows
java -jar target/ai-agent-platform.jar
```

**没有 key 也能跑**：自动降级到规则引擎，工具调用、检索、引用都正常，只是回答是模板拼的。

---

## 语音输入与图片问答

新版聊天页 `/ui/` 和原聊天页 `/ai/` 的输入区均提供语音输入和图片附件。

- 点击“语音输入”，允许麦克风权限，说话后点击“结束录音”。文字填入输入框，可以编辑后发送。单次最长录音 60 秒。
- 选择、粘贴或拖入 PNG、JPG、WebP 图片，单张最大 10 MB。图片会作为图片内容随问题发送给视觉大模型，由模型理解图像、提取文字和关键词并回答。
- 需要配置支持图片输入的 OpenAI 兼容视觉模型。图片分析结果随文本问答进入会话历史，可用于继续追问。原图保留在当前页面的消息预览中，刷新页面后历史记录展示文字分析结果。

默认语音输入使用浏览器的 SpeechRecognition 服务，支持情况与网络可用性取决于浏览器。建议使用 Chrome 或 Edge，通过 `http://localhost:8080` 或 HTTPS 访问，并授予麦克风权限。

图片问答可通过 `AI_VISION_BASE_URL`、`AI_VISION_API_KEY` 和 `AI_VISION_MODEL` 配置 OpenAI 兼容的视觉模型。例如可使用对应服务商提供的多模态模型名。未配置视觉服务地址或模型时，文本问答与语音输入仍可使用，图片问答会提示配置要求。Compose 部署时在 `.env` 中设置这些变量后重建 AI 服务。

需要使用服务端语音转写时，配置 OpenAI 兼容的音频转写服务。`SPEECH_BASE_URL` 应包含接口前缀，例如 `https://speech.example.com/v1`，后端会请求其 `/audio/transcriptions` 端点。

```properties
SPEECH_BASE_URL=https://speech.example.com/v1
SPEECH_API_KEY=your-speech-service-key
SPEECH_MODEL=whisper-1
```

Docker Compose 会读取这三个环境变量，配置后重新创建 AI 服务。接口密钥在服务端使用。浏览器会自动选择服务端录音转写。`GET /ai/input/capabilities` 返回 `serverSpeech` 和 `vision` 能力状态。

旅游站首页和搜索结果页共享语音、图片搜索入口。语音结束后按识别文字搜索，上传、粘贴或拖入图片后请求 `POST /ai/input/image`，视觉模型返回 `summary`、`text`、`keywords` 和 `query`，前端使用 `query` 跳转当前分类的搜索页。默认连接当前主机的 8080 端口，可通过页面 `meta[name="ai-agent-base"]` 指定 AI 服务地址。

## 1.1 Docker 运行

两套 compose，先起 trip（业务 + 中间件），再起 AI 平台：

```bash
# 1) 旅游站 + 网关 + 用户/文章/评论/搜索 + MySQL/Redis/Mongo/ES/Nacos
cd ../trip_cloud_52 && docker compose up -d

# 2) AI 平台（复用 trip 的 compose 网络，容器内按容器名访问 redis / trip-gateway）
cd ../ai-agent-platform && docker compose up --build -d

docker compose down            # 停止
```

trip 的 compose 已配好健康检查与启动顺序：MySQL / Redis / Mongo / ES / Nacos **就绪后**
才拉起业务服务和 `nacos-init`（写配置的初始化任务），`up -d` 后约 1-2 分钟全部可用。

```bash
docker compose ps              # 全是 healthy / Up 即就绪
docker compose logs -f         # 排障看这里
```

镜像为多阶段构建（maven 编译 → JRE 运行），内置 `HEALTHCHECK`，`docker ps` 会显示 `(healthy)`。

国内网络问题（拉不到基础镜像、Maven 报 `SSL peer shut down incorrectly`）的解决办法见
[docs/Docker部署与国内网络.md](docs/Docker部署与国内网络.md)。已内置：Maven 源华为云兜底 + HTTP 重试。

### 三个登录入口

| 入口 | 地址 | 说明 |
| --- | --- | --- |
| 旅游站前台 | http://127.0.0.1/ | 账号在 `trip_user` 表 |
| 运营端后台 | http://127.0.0.1:82/login.html | 同一套账号，按 `level` 分级 |
| AI 平台 | http://127.0.0.1:8080/ | 「旅游助手」领域需先登录 |

**服务没起时会明确提示**，而不是让人怀疑密码：

```
服务器离线，请先启动 Docker 服务（docker compose up -d）
```

- AI 平台：trip 网关不可达时 `/ai/auth/login` 返回 **503**（此前误报 401 账号密码错）；
- 运营端 / 旅游站：ajax 的 `fail` / `error` 回调里直接提示。

## 2. 两个领域，一套代码

| profile | 领域 | 工具 | 说明 |
| --- | --- | --- | --- |
| 默认 | `ota` | 10 个 | 车载 OTA 运维演示：车辆/部件版本、升级任务、故障码、网络监控、手册检索 |
| `trip` | `trip` | 4 个 | 直连 trip_cloud_52：查攻略、写游记、写评论、后台审核 |
| `doc` | `doc` | 5 个 | 文档知识库：上传 PDF/Word → 问答 |

对接真实旅游业务：`--spring.profiles.active=trip`（需 trip 那套服务已启动，网关 9999）。

**旅游业务需要登录**：账号即旅游网站账号（校验 `trip_user` 表），未登录时 `trip_*` 工具全部不暴露：

```bash
curl -c cookies.txt -X POST "http://127.0.0.1:8080/ai/auth/login?username=13xxxxxxxxx&password=****"
curl -b cookies.txt http://127.0.0.1:8080/ai/auth/me      # 当前用户
```

登录后调用业务接口用的是**该用户自己的 JWT**，不是配置里的公共账号。

角色由 `trip_user.level` 决定，**前端传的 role 一律忽略**：

| level | 角色 | 能做什么 |
| --- | --- | --- |
| ≥ 1000 | `admin` | 完全权限 |
| ≥ 11 | `operator` | 审核 / 评论 / 新增 / 删除 |
| 其它 | `viewer` | 查攻略 / **发游记** / **删除自己写的游记**（不能写评论、不能审核、不能删别人的） |

> 左侧「游记列表」也按角色过滤：运营及以上看全部，普通用户只看自己写的（标题变成「我的游记」）。
>
> 管理员额外有 `trip_user_admin`：创建 / 删除 / 查看用户。trip 侧 `/user/admin/*` 还会用管理员自己的 token
> 再判一次 `level >= 1000`，非管理员直接 501。

| 工具 | 作用 | 写操作 |
| --- | --- | --- |
| `trip_search_strategy` | 按目的地/关键词查攻略，或看详情 | - |
| `trip_create_travel` | 发布游记（真实落库，作者=当前登录用户） | ✅ |
| `trip_comment` | 给攻略或游记写评论 | ✅ |
| `trip_admin` | 后台游记列表、审核通过/拒绝、删除 | ✅ 需审批 |
| `trip_my_travel` | 我的游记：列表 / 删除自己写的（工具内做归属校验） | 直接执行 |
| `trip_user_admin` | 用户管理：创建 / 删除 / 查看（仅 admin） | ✅ |

### 旅游站点的运营端后台（Level 分级）

在克隆的旅游项目上补了一套能用的运营后台，权限按 `user_info.level` 分三级：

| 能力 | 普通用户(level<11) | 运营(≥11) | 管理员(≥1000) |
| --- | --- | --- | --- |
| 个人设置（头像/昵称/改密） | ✅ | ✅ | ✅ |
| 景区/攻略/游记/评论管理 | ❌ | ✅ | ✅ |
| 广告管理、配置刷新、数据管理 | ❌ | ❌ | ✅ |
| 用户管理（增删） | ❌ | ❌ | ✅ |

鉴权做了三层，越往里越硬：

```
① 前端菜单      按 level 隐藏（体验）
② 网关          GatewayAuthFilter：路径+方法 → 最低等级（真正拦截）
③ 业务服务      AdminGuard 兜底（防绕过网关直连）
```

实测（curl 直打网关，模拟绕过菜单）：

```
无 token 调审核        → 401 未登录
普通用户调审核         → 403 权限不足：需要运营
运营调审核             → 200
运营删轮播 / ES 初始化  → 403 权限不足：需要管理员
GET 列表 / 首页        → 200（读接口不拦）
```

另外补齐了：登录页（原来没有，token 是写死的占位串）、评论管理（攻略/游记两页 + 实时回填所属标题）、
配置刷新页（5 项服务连通性自检）、个人设置（保存/撤销、改密后强制重登）。

代码与改动集见 [trip-integration/](trip-integration/)。
### 与旅游站点联调修掉的问题

对接 trip_cloud_52（用户端 + 运营端）后逐一排查的故障与修法，见 [docs/联调记录.md](docs/联调记录.md)。
其中两个**只有真机才暴露**的：

1. **运营端全站白屏** —— 每个页面从 `ajax.googleapis.com` 加载 jQuery，国内不可达，阻塞所有后续脚本；
2. **审批代持** —— 写操作审批通过后，用审批人身份执行，导致游记作者被记成管理员。

另外三个线程切换导致登录态丢失（工具执行 / 流式问答），也都在这轮修掉。

**领域只在启动时选择**，查询当前值使用 `GET /ai/domain`；旧 POST 接口返回 HTTP 409。不同领域的实例应使用不同的索引数据库。`trip.ai.domain` 的取值影响以下配置：

领域通过 `trip.ai.domain` 切换，影响三处配置：

```
trip.ai.domain = ota / doc
   ├── 语料：RagSource 实现类各自 enabled() 判断
   ├── 工具：AgentTool.domain() → ToolRegistry 按领域过滤（"*" 表示所有领域可用）
   └── 人设：application-{profile}.yml 覆盖 system-prompt
```

Agent 循环、MCP 协议、流式输出、降级逻辑**完全复用**。

---

## 3. 能做什么

### 3.1 OTA 运维演示（默认领域）

问「LDC613P23R1000002 这台车现在什么情况？」：

```
get_vehicle_info → query_ota_task → query_fault_code ×2 → query_network_status
```

返回两个部件的失败任务表（含故障码、等级、原因），并按 P0 → P1 排处理顺序。

### 3.2 文档知识库

上传《10 万字 Java 面试题》PDF：

```
219,605 字 → 441 个切块 → 建索引 2.8s
```

问「线程池的核心参数有哪些？」，回答带表格、执行流程、拒绝策略，并在「参考」里标注来自第 35/36 题。

### 3.3 联网搜索

页面上点「🌐 联网搜索」，或请求体带 `webSearch: true`。

知识库没有的内容（如「JDK 21 虚拟线程」）会调 `web_search`（360 搜索为主、必应 RSS 兜底），再按需 `fetch_web_page` 抓正文，回答末尾给可点击来源。

工具预算上限保证不会「搜十次还不回答」：单轮最多 3 个、总计最多 6 个，超了注入系统消息强制总结。

---

## 4. 接口

```bash
# 问答（非流式）
curl -X POST http://127.0.0.1:8080/ai/chat \
  -H "Content-Type: application/json" \
  -d '{"sessionId":"s1","message":"E1041 怎么处理？","webSearch":false}

# 问答（SSE 流式）
curl -N -X POST http://127.0.0.1:8080/ai/chat/stream \
  -H "Content-Type: application/json" \
  -d '{"sessionId":"s1","message":"E1041 怎么处理？","webSearch":true}

# 上传文档
curl -X POST http://127.0.0.1:8080/ai/kb/upload -F "file=@面试题.pdf"

# 文档列表 / 知识库概况
curl http://127.0.0.1:8080/ai/kb/list
curl http://127.0.0.1:8080/ai/kb/stats

# 重建索引
curl -X POST http://127.0.0.1:8080/ai/rag/rebuild
```

SSE 事件：`meta`（模型信息）、`delta`（增量文本）、`reset`（丢弃已推送文本）、`tool`（工具调用）、`done`、`error`。

---

## 5. MCP

实现了 JSON-RPC 2.0 的 MCP 服务端，支持两种传输：

- **Streamable HTTP**：`POST /mcp`，可选 SSE 流式响应
- **老版 HTTP+SSE**：`GET /sse` 建连 + `POST /message` 发消息

> 已用**官方 MCP Python SDK**（`pip install mcp`）作为客户端实测互通：
> `initialize` 协商出版本 `2025-03-26`、`tools/list` 列出全部工具、`tools/call` 正常返回。

支持方法：`initialize`、`tools/list`、`tools/call`、`resources/list`、`resources/read`、`prompts/list`、`ping`、`notifications/*`。

```bash
curl -X POST http://127.0.0.1:8080/mcp \
  -H "Content-Type: application/json" \
  -H "Accept: application/json, text/event-stream" \
  -d '{"jsonrpc":"2.0","id":1,"method":"tools/list"}
```

资源（`resources/list`）暴露的是知识库里已导入的文档，uri 形如 `kb://doc/1`。

---

## 6. 配置

全部在 `application.yml`，前缀 `trip.ai`：

| 配置 | 默认 | 说明 |
| --- | --- | --- |
| `domain` | `ota` | 领域 |
| `llm.enabled` | `true` | false 则强制走规则引擎 |
| `llm.base-url` | `https://api.deepseek.com/v1` | 任何 OpenAI 兼容服务都行 |
| `llm.api-key` | `${DEEPSEEK_API_KEY:}` | 环境变量注入 |
| `llm.max-tool-rounds` | 6 | 最多几轮「模型→工具→模型」 |
| `llm.max-tools-per-round` | 3 | 单轮最多执行几个工具调用 |
| `rag.chunk-size` / `chunk-overlap` | 400 / 80 | 文档域是 600 / 120 |
| `rag.top-k` | 5 | 检索条数 |
| `rag.vector-weight` | 0.65 | 向量分权重，其余给 BM25 |
| `web-search.timeout-ms` | 6000 | 搜索/抓取超时 |

---

## 7. 数据存储

默认 **H2 内存库**：

```
jdbc:h2:mem:aiagent;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE
```

每次启动重建表并灌入演示数据，**重启后上传的文档会清空**。

要持久化，改成文件库即可：

```bash
java -jar target/ai-agent-platform.jar \
  --spring.datasource.url=jdbc:h2:file:./data/aiagent;MODE=MySQL;DATABASE_TO_LOWER=TRUE
```

---

## 8. 目录结构

```
src/main/java/com/kawa/ai/
├── AiApplication.java          启动类
├── agent/                      ReAct 循环、会话记忆、对话日志
├── llm/                        OpenAI 兼容客户端 + 规则引擎兜底
├── rag/                        切块、哈希向量、BM25、混合检索
│   └── source/                 语料源（OTA 文档 / 上传文档）
├── kb/                         PDF/Word 解析、知识库入库
├── tool/                       工具实现（OTA 5 个 + 文档 3 个 + 联网 2 个）
├── mcp/                        MCP 协议实现
├── websearch/                  联网搜索（360 + 必应兜底）
├── web/                        REST 接口
└── config/                     配置绑定

src/main/resources/
├── application.yml             默认（OTA 领域）
├── application-doc.yml         文档知识库领域
├── db/schema.sql               表结构（H2）
├── db/data.sql                 OTA 演示数据
└── static/ai/                  聊天页、文档上传页

trip-integration/                 与 trip_cloud_52 联调的改动集（源码 + diff，非本项目主代码）
```

---

## 9. 已知限制

- **H2 内存库**：重启丢数据（见第 7 节切换到文件库）；
- **向量模型**：默认是字符 n-gram 哈希向量（离线、可复现），语义召回不如真实 embedding，中文专有名词靠 BM25 补；
- **联网搜索**：抓的是搜索引擎 HTML/RSS，360 高频访问可能要求验证码，届时自动回落必应；
- **单机演示**：会话记忆和索引都在内存，没做多实例共享。
## 10. 上下文工程：子任务委派（spawn_subagent）

单 Agent 做多步任务时，工具返回的原始内容（日志、文档、报文）会全部堆进同一个上下文，
任务一长上下文就被污染，模型开始"忘记主线"。

这里的做法是把**互不依赖的子问题**委派给子 Agent：

```
主 Agent（只保留计划 + 结论）
   └─ spawn_subagent(task)  →  子 Agent（独立上下文）
                                 ├─ 调只读工具查数据
                                 ├─ 消化原始输出
                                 └─ 只回传结论 + 极简元信息
```

实测（公网 demo，问「查 VIN 部件版本」+「查 E1041 定义」两件事）：

```
子 Agent 完成：轮次=2 工具=[query_fault_code, search_ota_knowledge]
              消化=1877字符 回传=363字符 耗时=2674ms
```

**1,877 字符的原始工具输出没有进主上下文，只回传了 363 字符结论** —— 这就是上下文工程的实际收益。

约束（防跑偏 / 防滥用）：

| 约束 | 值 | 原因 |
| --- | --- | --- |
| 工具白名单 | 只读工具，写操作不可见 | 子 Agent 不能改数据 |
| 轮次上限 | 3 轮 | 防无限工具循环 |
| 单次超时 | 20 秒 | 防卡死主流程 |
| 递归 | 禁止嵌套派生（ThreadLocal 深度=1） | 防俄罗斯套娃 |
| 权限 | 继承主 Agent 的登录态与租户 | 子 Agent 不能越权查数据 |
| 回传 | 只回结论 + 轮次/工具/字符数 | 中间过程留在子上下文 |

什么时候该用：问题里有两个以上互不依赖的子问题，或某个子问题需要反复检索、会灌入大量原始内容。
简单单步问题不委派——委派本身也有成本（多一次模型调用）。
