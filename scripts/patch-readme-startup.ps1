$r = 'G:\北大青鸟\微服务代码2\ai-agent-platform\README.md'
$c = [System.IO.File]::ReadAllText($r, [System.Text.Encoding]::UTF8)

# 1) 删掉刚才追加在末尾的重复章节
$i = $c.IndexOf('## 启动（Docker 一键起）')
if ($i -ge 0) {
    $c = $c.Substring(0, $i).TrimEnd() + "`r`n"
    Write-Output "已移除末尾重复章节"
}

# 2) 用更完整的内容替换 1.1 Docker 运行
$old = @'
## 1.1 Docker 运行

```bash
docker compose up --build      # 构建并启动，访问 http://localhost:8080/ai/
docker compose down            # 停止
```
'@
$new = @'
## 1.1 Docker 运行

两套 compose，先起 trip（业务与中间件），再起 AI 平台：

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
'@
if ($c.Contains($old)) {
    $c = $c.Replace($old, $new)
    Write-Output "1.1 已扩写"
} else {
    Write-Output "1.1 锚点未匹配"
}

# 3) 公开 README 不放真实手机号
$c = $c.Replace('username=15111111111&password=1111', 'username=13xxxxxxxxx&password=****')

[System.IO.File]::WriteAllText($r, $c, (New-Object System.Text.UTF8Encoding($false)))
Write-Output ("含手机号 15111111111: " + ($c -match '15111111111'))
Write-Output ("README 大小: " + $c.Length)
