$ErrorActionPreference = 'Stop'
$ai = 'G:\北大青鸟\微服务代码2\ai-agent-platform'
Set-Location $ai
$repo = 'fuckvue/ai-agent-platform'
$input = "protocol=https`nhost=github.com`n`n"
$pass = (($input | git credential fill 2>$null) | Where-Object { $_ -like 'password=*' }) -replace '^password=', ''
$h = @{Authorization = "Bearer $pass"; 'User-Agent' = 'ai'; Accept = 'application/vnd.github+json'}
$api = "https://api.github.com/repos/$repo"

function Post-Json($url, $obj, $t = 240) {
    $body = [Text.Encoding]::UTF8.GetBytes(($obj | ConvertTo-Json -Depth 8 -Compress))
    for ($i = 1; $i -le 3; $i++) {
        try { return Invoke-RestMethod $url -Method Post -Headers $h -Body $body -ContentType 'application/json' -TimeoutSec $t }
        catch { Start-Sleep -Seconds 3 }
    }
    throw "POST 失败: $url"
}

# 不推送的东西：面经 / 简历 及其生成脚本
$blocklist = @(
    'scripts/gen-hkc-resume.ps1',
    'scripts/patch-resume.ps1',
    'scripts/patch-resume-tbox.ps1',
    'scripts/patch-resume-v2.ps1',
    'scripts/patch-resume-v3.ps1',
    'scripts/patch-resume-work.ps1',
    'scripts/add-ai-features.ps1',
    'scripts/add-welink-section.ps1',
    'scripts/rewrite-selfintro.ps1',
    'scripts/rewrite-qiyuan-qa.ps1',
    'scripts/fix-recap-pronunciation.ps1'
)

$ref = Invoke-RestMethod "$api/git/ref/heads/main" -Headers $h -TimeoutSec 60
$base = Invoke-RestMethod "$api/git/commits/$($ref.object.sha)" -Headers $h -TimeoutSec 60
$remoteTree = Invoke-RestMethod "$api/git/trees/$($base.tree.sha)?recursive=1" -Headers $h -TimeoutSec 120
$remote = @{}
foreach ($e in $remoteTree.tree) { if ($e.type -eq 'blob') { $remote[$e.path] = $e.sha } }
Write-Output ("远端文件数: " + $remote.Count)

$localPaths = git -c core.quotepath=false ls-files | Where-Object {
    ($_ -notmatch '面试|简历|resume') -and ($blocklist -notcontains $_)
}
Write-Output ("本地待同步文件数: " + ($localPaths | Measure-Object).Count)

$tree = @()
$uploaded = 0
foreach ($f in $localPaths) {
    $full = Join-Path $ai ($f -replace '/', '\')
    if (-not (Test-Path $full)) { continue }
    $sha = (git hash-object --no-filters $f).Trim()
    if ($remote.ContainsKey($f) -and $remote[$f] -eq $sha) { continue }
    $b64 = [Convert]::ToBase64String([IO.File]::ReadAllBytes($full))
    $blob = Post-Json "$api/git/blobs" @{content = $b64; encoding = 'base64'}
    $tree += @{path = $f; mode = '100644'; type = 'blob'; sha = $blob.sha}
    $uploaded++
}
Write-Output ("需上传: " + $uploaded)

# 远端有、本地没有的（排除被 blocklist 的）→ 删除
$deleted = @()
foreach ($p in $remote.Keys) {
    if ($localPaths -notcontains $p) {
        $deleted += $p
        $tree += @{path = $p; mode = '100644'; type = 'blob'; sha = $null}
    }
}
Write-Output ("需删除: " + $deleted.Count)
$deleted | Select-Object -First 10 | ForEach-Object { Write-Output ("  - " + $_) }

if ($tree.Count -eq 0) { Write-Output '没有变化，跳过'; exit 0 }

$nt = Post-Json "$api/git/trees" @{base_tree = $base.tree.sha; tree = $tree}
$msg = "feat(adapters): 新增 LangGraph 编排层与 Spring AI 工具调用示例（本机已验证）`n`n- agent-adapters/python-graph：plan→worker→merge 三节点图，worker 经 LangChain tool 调主工程 /ai/chat`n- agent-adapters/spring-ai-demo：Boot 3.4 + Spring AI 1.1.8，@Tool 注册 + ChatClient 工具循环，已跑通`n- README 记录框架能力与自研治理的边界；主工程未改动"
$nc = Post-Json "$api/git/commits" @{message = $msg; tree = $nt.sha; parents = @($ref.object.sha); author = @{name = 'ZJD'; email = '149457933+fuckvue@users.noreply.github.com'}}
Post-Json "$api/git/refs/heads/main" @{sha = $nc.sha; force = $true} 60 | Out-Null
Write-Output ("已推送: " + $nc.sha.Substring(0, 7))
