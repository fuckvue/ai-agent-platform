$ErrorActionPreference = 'Stop'
$trip = 'G:\北大青鸟\微服务代码2\trip_cloud_52'
$ai   = 'G:\北大青鸟\微服务代码2\ai-agent-platform'
$dst  = Join-Path $ai 'trip-integration'

Set-Location $trip

# ---------- 1. 取变更清单 ----------
$changed = @()
foreach ($line in (git -c core.quotepath=false status --porcelain)) {
    if ($line.Length -lt 4) { continue }
    $path = $line.Substring(3).Trim().Trim('"')
    if ($path -like '* -> *') { $path = ($path -split ' -> ')[-1].Trim('"') }
    if (-not (Test-Path (Join-Path $trip ($path -replace '/', '\')) -PathType Leaf)) { continue }
    $changed += $path
}

# 只同步这些范围；docs（面经/简历/联调记录）不推送
$keep = @(
    'trip-mgr-website-82/src/main/webapp/',
    'trip-website-80/src/main/webapp/',
    'trip-modules/trip-module-server-search-8050/src/main/java/',
    'trip-modules/trip-modules-server-article-8020/src/main/java/',
    'trip-gateway-9999/src/main/java/',
    'trip-modules/trip-module-server-user-8010/src/main/java/',
    'trip-common/trip-common-core/src/main/java/'
)
$files = $changed | Where-Object {
    $p = $_
    ($p -notmatch '面试|简历|/docs/') -and ($p -notmatch '\.pdf$') -and
    ($keep | Where-Object { $p.StartsWith($_) })
}
Write-Output ("待同步文件: " + $files.Count)

$copied = 0
foreach ($f in $files) {
    $src = Join-Path $trip ($f -replace '/', '\')
    $out = Join-Path $dst ($f -replace '/', '\')
    $dir = Split-Path $out -Parent
    if (-not (Test-Path $dir)) { New-Item -ItemType Directory -Path $dir -Force | Out-Null }
    Copy-Item $src $out -Force
    $copied++
}
Write-Output ("已复制: " + $copied)

# ---------- 2. README 同步 ----------
Copy-Item (Join-Path $trip 'README.md') (Join-Path $dst 'README-trip.md') -Force
Write-Output 'README → README-trip.md'

# ---------- 3. 重新生成 changes.diff ----------
Set-Location $trip
$diffPaths = $files
$tmp = New-TemporaryFile
$sb = New-Object Text.StringBuilder
[void]$sb.AppendLine('# 旅游微服务改造集（相对上游原项目的完整 diff）')
[void]$sb.AppendLine('# 生成方式：git diff HEAD -- <改造路径>；不含文档、简历、密钥')
[void]$sb.AppendLine('')
# 未跟踪文件先标记 intent-to-add，让 diff 能看到
$untracked = git -c core.quotepath=false ls-files --others --exclude-standard
foreach ($u in $untracked) { if ($diffPaths -contains $u) { git add -N $u 2>$null | Out-Null } }
$diff = git diff HEAD -- $diffPaths
[void]$sb.AppendLine(($diff -join "`n"))
[IO.File]::WriteAllText((Join-Path $dst 'changes.diff'), $sb.ToString(), (New-Object Text.UTF8Encoding($false)))
Write-Output ("changes.diff: " + [math]::Round((Get-Item (Join-Path $dst 'changes.diff')).Length / 1KB, 1) + " KB")

# ---------- 4. 脱敏：数据库凭据与模型密钥 ----------
$secretFiles = Get-ChildItem $dst -Recurse -File -Include *.yml,*.yaml,*.properties,*.md,*.diff
$sanitized = 0
foreach ($file in $secretFiles) {
    $text = [IO.File]::ReadAllText($file.FullName, [Text.Encoding]::UTF8)
    $orig = $text
    $text = [regex]::Replace($text, '(?m)(MYSQL_ROOT_PASSWORD:\s*)(?!\$\{)[^\r\n]+', '$1${MYSQL_ROOT_PASSWORD:-change-me-local}')
    $text = [regex]::Replace($text, '-p(?!\$\{)[^\s\x22\x27]+', '-p${MYSQL_ROOT_PASSWORD:-change-me-local}')
    $text = [regex]::Replace($text, '\$\{DB_PASSWORD:[^}]+\}', '${DB_PASSWORD:-change-me-local}')
    $text = [regex]::Replace($text, 'sk-[A-Za-z0-9]{20,}', 'sk-***REDACTED***')
    if ($text -ne $orig) {
        [IO.File]::WriteAllText($file.FullName, $text, (New-Object Text.UTF8Encoding($false)))
        $sanitized++
    }
}
Write-Output ("脱敏文件: " + $sanitized)
# ---------- 5. 再扫一遍有无残留密钥 ----------
$left = Get-ChildItem $dst -Recurse -File | Where-Object { $_.Extension -in '.yml','.yaml','.properties','.md','.diff','.java','.js','.html' } |
    Select-String -Pattern '(?i)(MYSQL_ROOT_PASSWORD:\s*(?!\$\{)\S+|\$\{DB_PASSWORD:[^}]+\}|mysql\s+-u\S+\s+-p(?!\$\{)\S+|sk-[A-Za-z0-9]{20,})' -ErrorAction SilentlyContinue
if ($left) { Write-Output '⚠️ 仍有残留：'; $left | ForEach-Object { Write-Output ("  " + $_.Path + ":" + $_.LineNumber) } }
else { Write-Output '密钥扫描：干净 ✅' }
