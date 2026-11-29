$ErrorActionPreference = 'Stop'
Set-Location 'G:\北大青鸟\微服务代码2\ai-agent-platform'
$repo = 'fuckvue/ai-agent-platform'
$input = "protocol=https`nhost=github.com`n`n"
$pass = (($input | git credential fill 2>$null) | Where-Object { $_ -like 'password=*' }) -replace '^password=', ''
$h = @{Authorization = "Bearer $pass"; 'User-Agent' = 'ai'; Accept = 'application/vnd.github+json'}
$api = "https://api.github.com/repos/$repo"

function Post-Json($url, $obj, $timeout = 180) {
    $body = [Text.Encoding]::UTF8.GetBytes(($obj | ConvertTo-Json -Depth 8 -Compress))
    for ($i = 1; $i -le 3; $i++) {
        try {
            return Invoke-RestMethod $url -Method Post -Headers $h -Body $body -ContentType 'application/json' -TimeoutSec $timeout
        } catch {
            Write-Output ("  重试 $i : " + $_.Exception.Message.Substring(0, [Math]::Min(60, $_.Exception.Message.Length)))
            Start-Sleep -Seconds 3
        }
    }
    throw "POST 失败: $url"
}

$ref = Invoke-RestMethod "$api/git/ref/heads/main" -Headers $h -TimeoutSec 60
$base = Invoke-RestMethod "$api/git/commits/$($ref.object.sha)" -Headers $h -TimeoutSec 60
Write-Output ("远端 HEAD: " + $ref.object.sha.Substring(0, 7))

$files = git -c core.quotepath=false diff --name-only HEAD~1 HEAD
$tree = @()
foreach ($f in $files) {
    $full = Join-Path (Get-Location) ($f -replace '/', '\')
    if (-not (Test-Path $full)) { continue }
    $bytes = [IO.File]::ReadAllBytes($full)
    $b64 = [Convert]::ToBase64String($bytes)
    Write-Output ("  上传 " + $f + " (" + [math]::Round($bytes.Length / 1KB) + " KB)")
    $blob = Post-Json "$api/git/blobs" @{content = $b64; encoding = 'base64'}
    Write-Output ("     blob " + $blob.sha.Substring(0, 8))
    $tree += @{path = $f; mode = '100644'; type = 'blob'; sha = $blob.sha}
}

$nt = Post-Json "$api/git/trees" @{base_tree = $base.tree.sha; tree = $tree}
$msg = (((git log -1 --format=%B) | Where-Object { $_ -ne '' }) -join "`n").Trim()
$nc = Post-Json "$api/git/commits" @{message = $msg; tree = $nt.sha; parents = @($ref.object.sha); author = @{name = 'ZJD'; email = '149457933+fuckvue@users.noreply.github.com'}}
$upd = Post-Json "$api/git/refs/heads/main" @{sha = $nc.sha; force = $true} 60
Write-Output ("新提交: " + $nc.sha.Substring(0, 7))
