# Docker 部署与国内网络配置

记录本项目的容器化过程，以及国内网络下遇到的问题和解决办法。

---

## 1. 一键启动

```bash
docker compose up --build -d    # 构建并启动
docker ps                       # 应该看到 (healthy)
docker compose down             # 停止
```

访问 http://localhost:8080/ai/

镜像为多阶段构建：

| 阶段 | 基础镜像 | 作用 |
| --- | --- | --- |
| build | `maven:3.8-eclipse-temurin-8` | 编译打包，产出 `ai-agent-platform.jar` |
| runtime | `eclipse-temurin:8-jre` | 只放 jar，不含源码和 Maven |

内置 `HEALTHCHECK`（调 `/actuator/health`），所以 `docker ps` 会显示健康状态。

---

## 2. 国内网络的两个坑

### 2.1 拉不到基础镜像（`auth.docker.io` 超时）

现象：

```
failed to fetch oauth token: Post "https://auth.docker.io/token":
dial tcp 184.173.136.86:443: connectex: A connection attempt failed...
```

**做法**：给 Docker 配镜像加速，编辑 `%USERPROFILE%\.docker\daemon.json`：

```json
{
  "registry-mirrors": [
    "https://docker.1panel.live",
    "https://docker.m.daocloud.io"
  ]
}
```

改完必须重启引擎：

```bash
docker desktop restart
docker info --format '{{json .RegistryConfig.Mirrors}}'
```

> 镜像源会失效，探测：`curl -o NUL -w "%{http_code}" https://<mirror>/v2/`
> 返回 `200` / `401` 可用，`000` 连不上。

### 2.2 Maven 下载报 `SSL peer shut down incorrectly`

现象：

```
Could not transfer artifact io.netty:netty-common:pom:4.1.101.Final from/to aliyun
(https://maven.aliyun.com/repository/public): ... SSL peer shut down incorrectly
```

阿里云偶发握手被掐，且原配置 `mirrorOf=central` 是单一来源，挂了没有后备。

**做法（已内置）**：

1. `.docker/maven-settings.xml` 里 `mirrorOf` 改成 `*,!huaweicloud`，并声明华为云仓库，
   阿里云失败自动落过去；最后还有官方 Central 兜底；
2. `Dockerfile` 的 `mvn` 加 `-Dmaven.wagon.http.retryHandler.count=4` 自动重试。

仍然失败时先重试一次（多为网络抖动）：

```bash
docker compose build --no-cache
```

---

## 3. 实测

```
$ docker ps
ai-agent-platform | Up (healthy) | 0.0.0.0:8080->8080/tcp

$ curl http://127.0.0.1:8080/ai/health
{"status":"UP","components":{"db":"UP","diskSpace":"UP","ping":"UP"}}

$ curl http://127.0.0.1:8080/ai/health
domain=ota tools=10 chunks=18

$ curl -H "X-Tenant-Id: default" http://127.0.0.1:8080/ai/tenant/current
{"tenantId":"default","maxRole":"admin","writeEnabled":true}
```

---

## 4. 常用命令

| 场景 | 命令 |
| --- | --- |
| 启动 / 停止 | `docker compose up -d` / `docker compose down` |
| 重新构建（不用缓存） | `docker compose build --no-cache` |
| 看容器状态 | `docker ps` |
| 跟日志 | `docker logs -f ai-agent-platform` |
| 进容器 | `docker exec -it ai-agent-platform sh` |
| 清构建缓存 | `docker builder prune -af` |
| 看空间占用 | `docker system df` |

---

## 5. 排错

| 现象 | 原因 | 解决 |
| --- | --- | --- |
| `failed to fetch oauth token` | Docker Hub 不可达 | 配 `registry-mirrors` 并重启引擎 |
| `SSL peer shut down incorrectly` | Maven 源握手失败 | 已内置华为云兜底 + 重试；仍失败就重跑 |
| 端口被占用 | 本机已有 8080 | 停本地进程，或改 compose 端口映射 |
| 容器 `unhealthy` | 启动慢 / 健康检查失败 | `docker logs` 看堆栈 |
| 中文乱码 | 缺时区/编码 | 镜像已设 `TZ=Asia/Shanghai`、`-Dfile.encoding=UTF-8` |
