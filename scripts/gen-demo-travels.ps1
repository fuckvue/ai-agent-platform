# 生成演示游记并写入 trip_article.travel（用 curl 调接口，避免 PS 网络栈问题）
$ErrorActionPreference = "Continue"
$key = $env:DEEPSEEK_API_KEY
if (-not $key) { throw "请先设置环境变量 DEEPSEEK_API_KEY（不要写进脚本）" }

$dests = @(
    @{ n = "西安"; t = "古城墙下的四天三夜" },
    @{ n = "成都"; t = "在成都的慢生活" },
    @{ n = "杭州"; t = "西湖边的两日闲逛" },
    @{ n = "厦门"; t = "鼓浪屿与环岛路" },
    @{ n = "三亚"; t = "海边躺平指南" },
    @{ n = "重庆"; t = "山城的夜与火锅" },
    @{ n = "丽江"; t = "古城与雪山" },
    @{ n = "青岛"; t = "栈桥边的啤酒与海风" },
    @{ n = "长沙"; t = "深夜的街头小吃" },
    @{ n = "苏州"; t = "园林里的半日" }
)

# 1) 管理员 token
$tokFile = Join-Path $env:TEMP "tk.json"
curl.exe -s --max-time 25 -o $tokFile -X POST -d "username=15111111111&password=1111" "http://127.0.0.1:9999/users/user/login" | Out-Null
$token = (Get-Content $tokFile -Raw -Encoding UTF8 | ConvertFrom-Json).data.token
if (-not $token) { Write-Host "拿不到 token，退出"; exit 1 }
Write-Host "管理员 token 就绪"

$ok = 0
foreach ($d in $dests) {
    $prompt = "你是旅行博主，写一篇中文游记。目的地：" + $d.n + "，标题参考：" + $d.t + "。`n" +
              "要求：`n1. 第一人称，像真实游记，有具体时间线、交通方式、花费感受、踩过的坑；`n" +
              "2. 不要提及具体酒店/商家品牌名；`n3. 正文 450-600 字，分 3-4 段。`n" +
              "只输出 JSON：{`"title`":`"...`",`"summary`":`"不超过 60 字`",`"day`":2,`"avgConsume`":800,`"content`":`"<p>段落1</p><p>段落2</p>`"}"

    $reqBody = @{
        model       = "deepseek-chat"
        messages    = @(@{ role = "user"; content = $prompt })
        temperature = 0.9
    } | ConvertTo-Json -Depth 6 -Compress
    $reqFile = Join-Path $env:TEMP "req.json"
    [System.IO.File]::WriteAllText($reqFile, $reqBody, (New-Object System.Text.UTF8Encoding($false)))

    $respFile = Join-Path $env:TEMP "resp.json"
    curl.exe -s --max-time 90 -o $respFile -H "Authorization: Bearer $key" -H "Content-Type: application/json" `
        --data-binary "@$reqFile" "https://api.deepseek.com/chat/completions" | Out-Null

    $resp = Get-Content $respFile -Raw -Encoding UTF8 | ConvertFrom-Json
    $text = $resp.choices[0].message.content
    if (-not $text) { Write-Host "  跳过 $($d.n)：模型无返回"; continue }
    $s = $text.IndexOf('{'); $e = $text.LastIndexOf('}')
    if ($s -lt 0 -or $e -le $s) { Write-Host "  跳过 $($d.n)：无法解析"; continue }
    $note = $text.Substring($s, $e - $s + 1) | ConvertFrom-Json

    $payload = @{
        title      = $note.title
        summary    = $note.summary
        destName   = $d.n
        authorId   = 1
        day        = $note.day
        avgConsume = $note.avgConsume
        content    = @{ content = $note.content }
    } | ConvertTo-Json -Depth 5 -Compress
    $payFile = Join-Path $env:TEMP "pay.json"
    [System.IO.File]::WriteAllText($payFile, $payload, (New-Object System.Text.UTF8Encoding($false)))

    $saveFile = Join-Path $env:TEMP "save.json"
    curl.exe -s --max-time 30 -o $saveFile -X POST -H "token: $token" -H "Content-Type: application/json" `
        --data-binary "@$payFile" "http://127.0.0.1:9999/article/travels/save" | Out-Null
    $r = Get-Content $saveFile -Raw -Encoding UTF8 | ConvertFrom-Json
    if ($r.code -eq 200) {
        $ok++
        Write-Host ("  [{0}] {1} - {2}" -f $r.data.id, $d.n, $r.data.title)
    } else {
        Write-Host "  失败 $($d.n): $($r.msg)"
    }
    Start-Sleep -Milliseconds 300
}
Write-Host "完成：成功写入 $ok 篇"
