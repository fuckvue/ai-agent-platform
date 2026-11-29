# 修复 36~42 号游记的正文与摘要（上一版通过管道写库导致中文乱码）
# 关键：SQL 文件用 UTF-8（无 BOM），拷进容器后由容器内的 mysql 读文件，避免 PowerShell 管道二次转码
$ErrorActionPreference = "Continue"
$proxy = "http://127.0.0.1:7897"
$ua = "ai-agent-platform-demo/1.0 (personal demo)"
$docker = "C:\Users\zjd11\AppData\Local\Programs\DockerDesktop\resources\bin\docker.exe"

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

$sqlAll = New-Object System.Text.StringBuilder
foreach ($t in $targets) {
    $enc = [uri]::EscapeDataString($t.city)
    $api = "https://zh.wikivoyage.org/w/api.php?action=query&prop=extracts&explaintext=1&format=json&exchars=3000&titles=$enc"
    $file = Join-Path $env:TEMP "wv2-$($t.city).json"
    curl.exe -s -x $proxy --max-time 45 -A $ua -o $file $api | Out-Null
    Start-Sleep -Milliseconds 1500

    $raw = Get-Content $file -Raw -Encoding UTF8
    if ($raw -notmatch '"extract"') { Write-Host "  跳过 $($t.city)"; continue }
    $j = $raw | ConvertFrom-Json
    $page = $j.query.pages.PSObject.Properties | Select-Object -First 1
    $extract = $page.Value.extract
    if (-not $extract -or $extract.Length -lt 100) { continue }

    $paras = ($extract -split "`n") | Where-Object { $_.Trim().Length -gt 20 } | Select-Object -First 8
    $html = ""
    foreach ($p in $paras) {
        $html += "<p>" + (Strip-Emoji ([System.Net.WebUtility]::HtmlEncode($p.Trim()))) + "</p>"
    }
    $html += "<p>—— 内容整理自维基导游《$($t.city)》，遵循 CC BY-SA 4.0</p>"

    $summary = Strip-Emoji ($paras | Select-Object -First 1)
    if ($summary.Length -gt 60) { $summary = $summary.Substring(0, 60) + "…" }

    [void]$sqlAll.AppendLine("DELETE FROM trip_article.travel_content WHERE id = $($t.id);")
    [void]$sqlAll.AppendLine("INSERT INTO trip_article.travel_content (id, content) VALUES ($($t.id), '$($html -replace "'", "''")');")
    [void]$sqlAll.AppendLine("UPDATE trip_article.travel SET summary = '$($summary -replace "'", "''")' WHERE id = $($t.id);")
    Write-Host ("  准备 {0} {1}：{2} 字" -f $t.id, $t.city, $html.Length)
    Start-Sleep -Milliseconds 400
}

$sqlPath = Join-Path $env:TEMP "fix-wv.sql"
[System.IO.File]::WriteAllText($sqlPath, $sqlAll.ToString(), (New-Object System.Text.UTF8Encoding($false)))
& $docker cp $sqlPath trip-mysql:/tmp/fix-wv.sql | Out-Null
& $docker exec trip-mysql sh -c "mysql -uroot -pzjd123456 --default-character-set=utf8mb4 < /tmp/fix-wv.sql" 2>&1 | Select-String -NotMatch 'Warning' | ForEach-Object { "  " + $_.Line }
Write-Host "写入完成"
