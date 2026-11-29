$r = 'G:\北大青鸟\微服务代码2\ai-agent-platform\README.md'
$lines = [System.IO.File]::ReadAllLines($r, [System.Text.Encoding]::UTF8)

$s = -1; $e = -1
for ($i = 0; $i -lt $lines.Count; $i++) {
    if ($lines[$i] -match '^## 1\.1 Docker') { $s = $i }
    if ($s -ge 0 -and $i -gt $s -and $lines[$i] -match '^## 2\.') { $e = $i; break }
}
if ($s -lt 0 -or $e -lt 0) { throw 'Docker 章节定位失败' }

$new = @(
    '## 1.1 Docker 运行',
    '',
    '两套 compose，先起 trip（业务 + 中间件），再起 AI 平台：',
    '',
    '```bash',
    '# 1) 旅游站 + 网关 + 用户/文章/评论/搜索 + MySQL/Redis/Mongo/ES/Nacos',
    'cd ../trip_cloud_52 && docker compose up -d',
    '',
    '# 2) AI 平台（复用 trip 的 compose 网络，容器内按容器名访问 redis / trip-gateway）',
    'cd ../ai-agent-platform && docker compose up --build -d',
    '',
    'docker compose down            # 停止',
    '```',
    '',
    'trip 的 compose 已配好健康检查与启动顺序：MySQL / Redis / Mongo / ES / Nacos **就绪后**',
    '才拉起业务服务和 `nacos-init`（写配置的初始化任务），`up -d` 后约 1-2 分钟全部可用。',
    '',
    '```bash',
    'docker compose ps              # 全是 healthy / Up 即就绪',
    'docker compose logs -f         # 排障看这里',
    '```',
    '',
    '镜像为多阶段构建（maven 编译 → JRE 运行），内置 `HEALTHCHECK`，`docker ps` 会显示 `(healthy)`。',
    '',
    '国内网络问题（拉不到基础镜像、Maven 报 `SSL peer shut down incorrectly`）的解决办法见',
    '[docs/Docker部署与国内网络.md](docs/Docker部署与国内网络.md)。已内置：Maven 源华为云兜底 + HTTP 重试。',
    '',
    '### 三个登录入口',
    '',
    '| 入口 | 地址 | 说明 |',
    '| --- | --- | --- |',
    '| 旅游站前台 | http://127.0.0.1/ | 账号在 `trip_user` 表 |',
    '| 运营端后台 | http://127.0.0.1:82/login.html | 同一套账号，按 `level` 分级 |',
    '| AI 平台 | http://127.0.0.1:8080/ | 「旅游助手」领域需先登录 |',
    '',
    '**服务没起时会明确提示**，而不是让人怀疑密码：',
    '',
    '```',
    '服务器离线，请先启动 Docker 服务（docker compose up -d）',
    '```',
    '',
    '- AI 平台：trip 网关不可达时 `/ai/auth/login` 返回 **503**（此前误报 401 账号密码错）；',
    '- 运营端 / 旅游站：ajax 的 `fail` / `error` 回调里直接提示。',
    ''
)

$before = if ($s -gt 0) { $lines[0..($s - 1)] } else { @() }
$after = if ($e -lt $lines.Count) { $lines[$e..($lines.Count - 1)] } else { @() }
$result = @($before) + $new + @($after)
[System.IO.File]::WriteAllLines($r, $result, (New-Object System.Text.UTF8Encoding($false)))
Write-Output "已替换 Docker 章节（原 $($e - $s) 行 → 新 $($new.Count) 行）"
