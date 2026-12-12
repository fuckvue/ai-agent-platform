FROM python:3.12-slim
WORKDIR /app
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt
COPY graph.py api.py ./
ENV LANGGRAPH_CHECKPOINT_PATH=/data/checkpoints.sqlite
VOLUME ["/data"]
EXPOSE 8090
CMD ["uvicorn", "api:app", "--host", "0.0.0.0", "--port", "8090"]
