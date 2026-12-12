"""
LangGraph 编排服务：把「一个问题」拆成子问题，分别交给 Java Agent 平台处理，再汇总。

为什么要有这一层：
    Java 侧（AiAgent）是单 Agent 的 ReAct 循环，做「一次问答」很稳；
    但「一个问题里含多个互不依赖的子问题」时，单循环会来回跳、上下文容易被灌满。
    这里用 LangGraph 的状态图做编排层：plan → worker（并发子问题）→ merge。

用法：
    python graph.py "帮我查 E1041 怎么处理，另外这台车现在什么版本 VIN 尾号 1234"
    python graph.py --offline "..."      # 不调 Java 平台，只跑图（演示/面试用）
"""
from __future__ import annotations

import json
import os
import sys
from concurrent.futures import ThreadPoolExecutor
from typing import Annotated, List, TypedDict

import httpx
from langchain_core.messages import HumanMessage, SystemMessage
from langchain_core.tools import tool
from langchain_openai import ChatOpenAI
from langgraph.graph import END, StateGraph

JAVA_AGENT_URL = os.getenv("JAVA_AGENT_URL", "http://127.0.0.1:8080/ai/chat")
ACCESS_CODE = os.getenv("AI_ACCESS_CODE", "demo3405")
OFFLINE = os.getenv("OFFLINE_MODE", "0") == "1"


def llm() -> ChatOpenAI:
    """统一走 OpenAI 兼容协议，换模型只改环境变量。"""
    return ChatOpenAI(
        model=os.getenv("LLM_MODEL", "deepseek-chat"),
        base_url=os.getenv("LLM_BASE_URL", "https://api.deepseek.com/v1"),
        api_key=os.getenv("DEEPSEEK_API_KEY", ""),
        temperature=0,
    )


@tool
def ask_java_agent(question: str) -> str:
    """调用 Java Agent 平台回答一个具体问题（查故障码、查车辆、查知识库）。"""
    if OFFLINE:
        return f"[offline] 收到子问题：{question}（未连接 Java 平台）"
    try:
        resp = httpx.post(
            JAVA_AGENT_URL,
            json={"sessionId": f"graph-{abs(hash(question)) % 100000}", "message": question, "role": "viewer"},
            headers={"X-Access-Code": ACCESS_CODE},
            timeout=90,
        )
        resp.raise_for_status()
        data = resp.json()
        return data.get("data", {}).get("answer", "") or json.dumps(data, ensure_ascii=False)[:500]
    except Exception as e:  # 平台没起时不阻塞整张图
        return f"[Java 平台不可用] {e}"


class State(TypedDict):
    question: str
    sub_questions: List[str]
    answers: Annotated[List[str], lambda a, b: a + b]
    final: str


PLAN_PROMPT = """你是任务规划器。把用户问题拆成互不依赖的子问题，最多 2 个，每个都要能独立回答。
只输出 JSON 数组，例如 ["子问题1","子问题2"]；如果问题本身很单一，就输出只含一个元素的数组。"""

MERGE_PROMPT = """你是汇总器。根据子问题的答案，给用户一段完整回答：
先给结论，再给依据；不要重复罗列子问题原文，不要编造子问题里没有的信息。"""


def plan_node(state: State) -> dict:
    resp = llm().invoke([SystemMessage(PLAN_PROMPT), HumanMessage(state["question"])])
    text = resp.content.strip()
    try:
        subs = json.loads(text[text.find("["): text.rfind("]") + 1])
    except Exception:
        subs = [state["question"]]
    return {"sub_questions": subs[:2]}


def worker_node(state: State) -> dict:
    # 这里走 LangChain 的工具接口；各子问题并发调用 Java Agent 平台。
    with ThreadPoolExecutor(max_workers=2) as executor:
        answers = list(executor.map(
            ask_java_agent.invoke,
            ({"question": question} for question in state["sub_questions"]),
        ))
    return {"answers": answers}


def merge_node(state: State) -> dict:
    joined = "\n\n".join(
        f"子问题：{q}\n答案：{a}" for q, a in zip(state["sub_questions"], state["answers"])
    )
    resp = llm().invoke([SystemMessage(MERGE_PROMPT), HumanMessage(joined)])
    return {"final": resp.content}


def build_graph(checkpointer=None):
    g = StateGraph(State)
    g.add_node("plan", plan_node)
    g.add_node("worker", worker_node)
    g.add_node("merge", merge_node)
    g.set_entry_point("plan")
    g.add_edge("plan", "worker")
    g.add_edge("worker", "merge")
    g.add_edge("merge", END)
    return g.compile(checkpointer=checkpointer)


def main() -> None:
    args = [a for a in sys.argv[1:] if a != "--offline"]
    if "--offline" in sys.argv:
        os.environ["OFFLINE_MODE"] = "1"
        globals()["OFFLINE"] = True
    question = " ".join(args) or "E1041 怎么处理"
    app = build_graph()
    out = app.invoke({"question": question, "sub_questions": [], "answers": [], "final": ""})
    print("问题：", question)
    print("子问题：", out["sub_questions"])
    print("\n=== 最终回答 ===\n" + out["final"])


if __name__ == "__main__":
    main()
