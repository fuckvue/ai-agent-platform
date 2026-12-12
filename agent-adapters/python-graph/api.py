from __future__ import annotations

import os
import sqlite3
from contextlib import asynccontextmanager
from typing import Any

from fastapi import FastAPI, HTTPException
from pydantic import BaseModel, Field
from langgraph.checkpoint.sqlite import SqliteSaver

from graph import build_graph


class OrchestrationRequest(BaseModel):
    question: str = Field(min_length=1, max_length=4000)
    thread_id: str = Field(min_length=1, max_length=128)


@asynccontextmanager
async def lifespan(app: FastAPI):
    database_path = os.getenv("LANGGRAPH_CHECKPOINT_PATH", "./data/checkpoints.sqlite")
    os.makedirs(os.path.dirname(os.path.abspath(database_path)), exist_ok=True)
    connection = sqlite3.connect(database_path, check_same_thread=False)
    checkpointer = SqliteSaver(connection)
    checkpointer.setup()
    app.state.graph = build_graph(checkpointer=checkpointer)
    try:
        yield
    finally:
        connection.close()


app = FastAPI(title="AI Agent LangGraph Orchestrator", lifespan=lifespan)


@app.get("/health")
def health() -> dict[str, str]:
    return {"status": "UP"}


@app.post("/orchestrate")
def orchestrate(request: OrchestrationRequest) -> dict[str, Any]:
    try:
        result = app.state.graph.invoke(
            {"question": request.question, "sub_questions": [], "answers": [], "final": ""},
            config={"configurable": {"thread_id": request.thread_id}},
        )
        return {
            "threadId": request.thread_id,
            "subQuestions": result["sub_questions"],
            "answer": result["final"],
        }
    except Exception as error:
        raise HTTPException(status_code=502, detail="LangGraph orchestration failed") from error
