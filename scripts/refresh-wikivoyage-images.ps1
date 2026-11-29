# 用维基 pageimages（每页主图）重新下载封面，替换掉之前重复的图
$ErrorActionPreference = "Continue"
$proxy = "http://127.0.0.1:7897"
$ua = "ai-agent-platform-demo/1.0 (personal demo)"
$imgDir = "G:\北大青鸟\微服务代码2\ai-agent-platform\data\wikivoyage"
if (-not (Test-Path $imgDir)) { New-Item -ItemType Directory -Path $imgDir -Force | Out-Null }

$cities = @("成都", "西安", "杭州", "厦门", "三亚", "重庆", "丽江", "青岛", "长沙", "苏州")
foreach ($city in $cities) {
    $enc = [uri]::EscapeDataString($city)
    $u = "https://zh.wikivoyage.org/w/api.php?action=query&prop=pageimages&piprop=thumbnail&pithumbsize=900&format=json&titles=$enc"
    $tmp = Join-Path $env:TEMP "pi.json"
    curl.exe -s -x $proxy --max-time 40 -A $ua -o $tmp $u | Out-Null
    Start-Sleep -Milliseconds 1500
    $raw = Get-Content $tmp -Raw -Encoding UTF8
    if ($raw -notmatch '"source":"([^"]+)"') { Write-Host "  $city 无主图，保留原图"; continue }
    $src = $matches[1]
    # 跳过 SVG/地图类主图
    if ($src -match '(?i)\.svg') { Write-Host "  $city 主图是矢量图，跳过"; continue }

    $ext = "jpg"
    if ($src -match '(?i)\.png') { $ext = "png" }
    $local = Join-Path $imgDir ("$city." + $ext)
    curl.exe -s -x $proxy --max-time 90 -A $ua -o $local $src | Out-Null
    if ((Test-Path $local) -and ((Get-Item $local).Length -gt 20000)) {
        $kb = [math]::Round((Get-Item $local).Length / 1KB, 0)
        Write-Host ("  {0} -> {1}  {2} KB" -f $city, (Split-Path $src -Leaf).Substring(0, [Math]::Min(40, (Split-Path $src -Leaf).Length)), $kb)
    } else {
        Write-Host "  $city 下载失败"
    }
}

Write-Host "=== 各图指纹（应各不相同）==="
Get-ChildItem $imgDir | ForEach-Object {
    $h = (Get-FileHash $_.FullName -Algorithm MD5).Hash.Substring(0, 8)
    "{0,-12} {1,7:N0} KB  {2}" -f $_.Name, ($_.Length / 1KB), $h
}
