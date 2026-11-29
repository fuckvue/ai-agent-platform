# 从维基导游抓取城市指南，写入 trip 游记（含图片）
# 依据 CC BY-SA 4.0，正文保留来源链接
$ErrorActionPreference = "Continue"
$proxy = "http://127.0.0.1:7897"
$ua = "ai-agent-platform-demo/1.0 (personal demo; contact: local-only)"
$imgDir = "G:\北大青鸟\微服务代码2\ai-agent-platform\data\wikivoyage"
if (-not (Test-Path $imgDir)) { New-Item -ItemType Directory -Path $imgDir -Force | Out-Null }

$cities = @("成都", "西安", "杭州", "厦门", "三亚", "重庆", "丽江", "青岛", "长沙", "苏州")

# 去掉 emoji 等 4 字节字符（trip 库是 utf8mb3，存不了）
function Strip-Emoji($s) {
    if (-not $s) { return "" }
    return [regex]::Replace($s, '[\uD800-\uDBFF][\uDC00-\uDFFF]', '')
}

# 管理员 token
$tokFile = Join-Path $env:TEMP "tk3.json"
curl.exe -s --max-time 25 -o $tokFile -X POST -d "username=15111111111&password=1111" "http://127.0.0.1:9999/users/user/login" | Out-Null
$token = (Get-Content $tokFile -Raw -Encoding UTF8 | ConvertFrom-Json).data.token
if (-not $token) { Write-Host "拿不到 token"; exit 1 }

# 已存在的标题，避免重复导入
$listFile = Join-Path $env:TEMP "tl.json"
curl.exe -s --max-time 25 -o $listFile "http://127.0.0.1:9999/article/travels/list" | Out-Null
$existing = @()
try {
    $existing = (Get-Content $listFile -Raw -Encoding UTF8 | ConvertFrom-Json).data | ForEach-Object { $_.title }
} catch { }

Write-Host "token 就绪，开始抓取（每次请求间隔 1.5s，遵守维基限流）"
$ok = 0
foreach ($city in $cities) {
    $title = "$city 旅行指南（维基导游）"
    if ($existing -contains $title) { Write-Host "  已存在，跳过 $city"; continue }

    $enc2 = [uri]::EscapeDataString($city)
    $api = "https://zh.wikivoyage.org/w/api.php?action=query&prop=extracts&explaintext=1&format=json&exchars=3000&titles=$enc2"
    $txtFile = Join-Path $env:TEMP "wv2-$city.json"
    curl.exe -s -x $proxy --max-time 45 -A $ua -o $txtFile $api | Out-Null
    Start-Sleep -Milliseconds 1500

    $raw = Get-Content $txtFile -Raw -Encoding UTF8
    if ($raw -notmatch '"extract"') { Write-Host "  跳过 $city（接口限流或无正文）"; continue }
    $j = $raw | ConvertFrom-Json
    $page = $j.query.pages.PSObject.Properties | Select-Object -First 1
    $extract = $page.Value.extract
    if (-not $extract -or $extract.Length -lt 100) { Write-Host "  跳过 $city"; continue }

    # 图片
    $imgApi = "https://zh.wikivoyage.org/w/api.php?action=query&prop=images&format=json&imlimit=20&titles=$enc2"
    $imgFile = Join-Path $env:TEMP "wvi2-$city.json"
    curl.exe -s -x $proxy --max-time 45 -A $ua -o $imgFile $imgApi | Out-Null
    Start-Sleep -Milliseconds 1500

    $coverUrl = $null
    $rawImg = Get-Content $imgFile -Raw -Encoding UTF8
    if ($rawImg -match '"images"') {
        $ij = $rawImg | ConvertFrom-Json
        $ipage = $ij.query.pages.PSObject.Properties | Select-Object -First 1
        $cand = @($ipage.Value.images | Where-Object {
            $_.title -match '\.(jpg|jpeg)$' -and $_.title -notmatch '(?i)(icon|logo|map|commons|symbol|flag|banner)'
        } | Select-Object -First 1)
        if ($cand.Count -gt 0) {
            $ft = [uri]::EscapeDataString($cand[0].title)
            $infoApi = "https://zh.wikivoyage.org/w/api.php?action=query&prop=imageinfo&iiprop=url&iiurlwidth=900&format=json&titles=$ft"
            $infoFile = Join-Path $env:TEMP "wvinfo2.json"
            curl.exe -s -x $proxy --max-time 45 -A $ua -o $infoFile $infoApi | Out-Null
            Start-Sleep -Milliseconds 1500
            $rawInfo = Get-Content $infoFile -Raw -Encoding UTF8
            if ($rawInfo -match '"thumburl"') {
                $info = $rawInfo | ConvertFrom-Json
                $ip = $info.query.pages.PSObject.Properties | Select-Object -First 1
                $thumb = $ip.Value.imageinfo[0].thumburl
                $localPath = Join-Path $imgDir "$city.jpg"
                curl.exe -s -x $proxy --max-time 60 -A $ua -o $localPath $thumb | Out-Null
                if ((Test-Path $localPath) -and ((Get-Item $localPath).Length -gt 20000)) {
                    $coverUrl = "http://127.0.0.1:8080/ai/assets/" + [uri]::EscapeDataString("$city.jpg")
                }
            }
        }
    }

    $paras = ($extract -split "`n") | Where-Object { $_.Trim().Length -gt 20 } | Select-Object -First 8
    $html = ""
    foreach ($p in $paras) {
        $safe = Strip-Emoji ([System.Net.WebUtility]::HtmlEncode($p.Trim()))
        $html += "<p>$safe</p>"
    }
    $src = "https://zh.wikivoyage.org/wiki/" + $enc2
    $html += "<p>—— 内容整理自维基导游《$city》条目，遵循 CC BY-SA 4.0 授权，原文：<a href=`"$src`">$src</a></p>"

    $summary = Strip-Emoji ($paras | Select-Object -First 1)
    if ($summary.Length -gt 60) { $summary = $summary.Substring(0, 60) + "…" }

    $payload = @{
        title      = $title
        summary    = $summary
        destName   = $city
        authorId   = 1
        day        = 3
        avgConsume = 1200
        coverUrl   = $coverUrl
        content    = @{ content = $html }
    } | ConvertTo-Json -Depth 5 -Compress
    $payFile = Join-Path $env:TEMP "wvpay2.json"
    [System.IO.File]::WriteAllText($payFile, $payload, (New-Object System.Text.UTF8Encoding($false)))

    $saveFile = Join-Path $env:TEMP "wvsave2.json"
    curl.exe -s --max-time 30 -o $saveFile -X POST -H "token: $token" -H "Content-Type: application/json" `
        --data-binary "@$payFile" "http://127.0.0.1:9999/article/travels/save" | Out-Null
    $r = Get-Content $saveFile -Raw -Encoding UTF8 | ConvertFrom-Json
    if ($r.code -eq 200) {
        $ok++
        $imgMark = if ($coverUrl) { "有图" } else { "无图" }
        Write-Host ("  [{0}] {1}  {2}  {3} 字" -f $r.data.id, $city, $imgMark, $extract.Length)
    } else {
        Write-Host "  失败 $city : $($r.msg)"
    }
    Start-Sleep -Milliseconds 800
}
Write-Host "完成：新增 $ok 篇"
