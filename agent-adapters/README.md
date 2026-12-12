# agent-adapters · 给主工程做「框架对照」的两个适配层

主工程（`src/main/java/com/kawa/ai`）里的 Agent、工具注册、MCP、治理都是手写的。
这里放两个**最小可运行**的适配示例，用来回答一个面试问题：

> "这些能力用现成框架怎么做？你为什么手写？"

| 目录 | 框架 | 语言/版本 | 跑得起来吗 |
| --- | --- | --- | --- |
| `python-graph/` | **LangGraph + LangChain** | Python 3.10+ | ✅ 本机已验证 |
| `spring-ai-demo/` | **Spring AI** | Java 17 + Spring Boot 3.4 | ✅ 本机已验证（JDK17） |

两个示例都**不修改主工程**，是独立目录；主工程仍是 Spring Boot 2.7 + JDK 8。

---

## 一、python-graph（LangGraph 编排层）

**做什么**：把一个问题拆成子问题 → 分别交给主工程的 Java Agent（`/ai/chat`）→ 汇总。

```
plan（LLM 拆子问题）
   ↓
worker（LangChain tool → 调用 Java /ai/chat）
   ↓
merge（LLM 汇总）
```

**跑法**：

```bash
pip install -r requirements.txt

# 离线跑（不连 Java 平台，只验证图）
python graph.py --offline "E1041 怎么处理"

# 连 Java 平台跑（主工程 docker compose up -d 之后）
$env:JAVA_AGENT_URL="http://127.0.0.1:8080/ai/chat"
$env:AI_ACCESS_CODE="demo3405"
$env:DEEPSEEK_API_KEY="sk-..."
python graph.py "E1041 怎么处理，另外 VIN xxx 现在什么版本"
```

**实测输出（离线）**：

```
问题： 帮我查 E1041 怎么处理，另外 VIN LSG12345678901234 现在什么版本
子问题： ['E1041 怎么处理', 'VIN LSG12345678901234 当前是什么版本']
=== 最终回答 === ...（汇总节点输出）
```

**面试怎么讲**：

> "Java 侧是单 Agent 的 ReAct 循环，做单次问答很稳；但一个提问里含多个互不依赖的子问题时，
> 单循环会来回跳、上下文容易被灌满。
> 所以我用 LangGraph 加了一层编排：plan 节点拆子问题、worker 节点调 Java 平台（LangChain 的 tool 封装）、merge 节点汇总。
> 这一层不改主服务，只做编排，出问题也不影响主链路。"

---

## 二、spring-ai-demo（Spring AI 工具注册 + 对话编排）

**做什么**：用 `@Tool` 注解注册工具，用 `ChatClient` 让框架自动跑工具调用循环——**替代手写的 ToolRegistry + ReAct 循环**。

```java
String answer = chatClient.prompt()
        .user("E1041 怎么处理？VIN xxx 现在什么版本")
        .tools(otaTools)          // 框架负责 schema 生成 + 工具调用
        .call()
        .content();
```

**跑法**：

```powershell
$env:JAVA_HOME="C:\Program Files\Eclipse Adoptium\jdk-17.0.21.10002-hotspot"
$env:DEEPSEEK_API_KEY="sk-..."
$env:LLM_BASE_URL="https://api.deepseek.com"
$env:LLM_MODEL="deepseek-chat"
mvn -q -DskipTests package
java -jar target/spring-ai-demo-1.0.0.jar
```

**为什么是独立目录**：Spring AI 1.0 要求 **Spring Boot 3.x + JDK 17**，主工程是 **Boot 2.7 + JDK 8**，
直接加依赖会拖垮整个工程，所以做成独立示例，用同一套 OpenAI 兼容协议连同一个模型。

**面试怎么讲（这是关键）**：

> "Spring AI 我在独立示例里跑通过：`@Tool` 注册工具、`ChatClient` 跑工具调用循环，
> 相比手写 ToolRegistry 省掉了 schema 生成和循环控制。
> 但生产上我没把它换进来，两个原因：
> 一是版本——主工程是 Boot 2.7 + JDK 8，Spring AI 要 Boot 3 + JDK 17，升不动；
> 二是它不管治理——权限、审批、超时、幂等、租户隔离框架里没有，这些是我自研 ToolGovernor 的原因。
> 框架省的是接线，省不了治理。"

---

## 三、这张表要背下来（被问"框架 vs 自研"时用）

| 能力 | 框架能做 | 要不要换 |
| --- | --- | --- |
| 模型接入（OpenAI 兼容） | ✅ ChatClient / ChatOpenAI | 可换 |
| 工具注册 + JSON Schema | ✅ @Tool / StructuredTool | 可换 |
| ReAct 工具循环 | ✅ 内建 | 可换 |
| 会话窗口记忆 | ✅ ChatMemory | 可换 |
| 向量检索 | ✅ VectorStore | 可换 |
| **工具权限 / 审批** | ❌ | **自研** |
| **超时 / 幂等 / 租户隔离** | ❌ | **自研** |
| **MCP Server（自实现）** | ⚠️ 有，但已验证过 | 可保留 |
| **评测 / 黄金集 / 门禁** | ❌ | **自研** |
| **领域切换 / 人设配置化** | ⚠️ 部分 | 保留 |

**结论一句话**：
> "框架省的是接线，省不了治理。而我的差异点恰好在治理。"
