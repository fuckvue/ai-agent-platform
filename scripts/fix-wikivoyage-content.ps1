# 给维基导游导入的游记补齐正文与摘要（36~42 号缺失）
$ErrorActionPreference = "Continue"
$proxy = "http://127.0.0.1:7897"
$ua = "ai-agent-platform-demo/1.0 (personal demo)"
$mysql = "C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe"
$docker = "C:\Users\zjd11\AppData\Local\Programs\DockerDesktop\resources\bin\docker.exe"

# 旅行 id -> 城市
$targets = @(
    @{ id = 36; city = "厦门" },
    @{ id = 37; city = "三亚" },
    @{ id = 38; city = "重庆" },
    @{ id = 39; city = "丽江" },
    @{ id = 40; city = "青岛" },
    @{ id = 41; city = "长沙" },
    @{ id = 42; city = "苏州" }
)

function Strip-Emoji($s) {
    if (-not $s) { return "" }
    return [regex]::Replace($s, '[\uD800-\uDBFF][\uDC00-\uDFFF]', '')
}

foreach ($t in $targets) {
    $enc = [uri]::EscapeDataString($t.city)
    $api = "https://zh.wikivoyage.org/w/api.php?action=query&prop=extracts&explaintext=1&format=json&exchars=3000&titles=$enc"
    $file = Join-Path $env:TEMP "wv-fix-$($t.city).json"
    curl.exe -s -x $proxy --max-time 45 -A $ua -o $file $api | Out-Null
    Start-Sleep -Milliseconds 1500

    $raw = Get-Content $file -Raw -Encoding UTF8
    if ($raw -notmatch '"extract"') { Write-Host "  跳过 $($t.city)（接口限流）"; continue }
    $j = $raw | ConvertFrom-Json
    $page = $j.query.pages.PSObject.Properties | Select-Object -First 1
    $extract = $page.Value.extract
    if (-not $extract -or $extract.Length -lt 100) { Write-Host "  跳过 $($t.city)（无正文）"; continue }

    $paras = ($extract -split "`n") | Where-Object { $_.Trim().Length -gt 20 } | Select-Object -First 8
    $html = ""
    foreach ($p in $paras) {
        $safe = Strip-Emoji ([System.Net.WebUtility]::HtmlEncode($p.Trim()))
        $html += "<p>$safe</p>"
    }
    $src = "https://zh.wikivoyage.org/wiki/" + $enc
    $html += "<p>—— 内容整理自维基导游《$($t.city)》，遵循 CC BY-SA 4.0，原文：<a href=`"$src`">$src</a></p>"

    $summary = Strip-Emoji ($paras | Select-Object -First 1)
    if ($summary.Length -gt 60) { $summary = $summary.Substring(0, 60) + "…" }
    $summaryEsc = $summary -replace "'", "''"
    $htmlEsc = $html -replace "'", "''"

    $sql = @"
UPDATE trip_article.travel_content SET content = '$htmlEsc' WHERE id = $($t.id);
INSERT INTO trip_article.travel_content (id, content)
SELECT $($t.id), '$htmlEsc' FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM trip_article.travel_content WHERE id = $($t.id));
UPDATE trip_article.travel SET summary = '$summaryEsc' WHERE id = $($t.id);
"@
    $sqlFile = Join-Path $env:TEMP "fix-$($t.id).sql"
    [System.IO.File]::WriteAllText($sqlFile, $sql, (New-Object System.Text.UTF8Encoding($true)))
    Get-Content $sqlFile -Raw | & $docker exec -i trip-mysql mysql -uroot -pzjd123456 --default-character-set=utf8mb4 2>&1 | Out-Null
    Write-Host ("  [{0}] {1}  正文 {2} 字  摘要：{3}" -f $t.id, $t.city, $extract.Length, $summary.Substring(0, [Math]::Min(20, $summary.Length)))
}
Write-Host "完成"
