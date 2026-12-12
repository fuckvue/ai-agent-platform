# 审计前后端接口：抽出前端调用的 URL，逐个探测
$ErrorActionPreference = "Continue"
$base = "G:\北大青鸟\微服务代码2\trip_cloud_52"
$gateway = "http://127.0.0.1:9999"

$dirs = @(
    @{ name = "site"; path = "$base\trip-website-80\src\main\webapp" },
    @{ name = "mgr";  path = "$base\trip-mgr-website-82\src\main\webapp" }
)

$calls = @()
foreach ($d in $dirs) {
    Get-ChildItem $d.path -Recurse -Include *.js -File -ErrorAction SilentlyContinue | ForEach-Object {
        $c = [System.IO.File]::ReadAllText($_.FullName, [System.Text.Encoding]::UTF8)
        foreach ($m in [regex]::Matches($c, 'ajax(?:Get|Post|Request)\(\s*"(\w+)"\s*,\s*"([^"]+)"')) {
            $calls += [pscustomobject]@{ front = $d.name; service = $m.Groups[1].Value; path = $m.Groups[2].Value; file = $_.Name }
        }
        foreach ($m in [regex]::Matches($c, 'getServiceUrl\("(\w+)"\)\s*\+\s*"([^"]+)"')) {
            $calls += [pscustomobject]@{ front = $d.name; service = $m.Groups[1].Value; path = $m.Groups[2].Value; file = $_.Name }
        }
    }
}

# 去重 + 去掉动态片段（/id、+ id 等）
$uniq = $calls | ForEach-Object {
    $p = $_.path -replace '\?.*$', ''
    [pscustomobject]@{ front = $_.front; service = $_.service; path = $p }
} | Sort-Object front, service, path -Unique

Write-Host ("共发现 " + $uniq.Count + " 个不同接口")
$results = @()
$i = 0
foreach ($u in $uniq) {
    $i++
    if ($u.path -match '\+') { continue }   # 动态拼接的跳过
    $url = "$gateway/$($u.service)$($u.path)"
    $out = Join-Path $env:TEMP "audit.json"
    $code = curl.exe -s --max-time 25 -o $out -w "%{http_code}" -H "token: token" -H "token: $script:adminToken" $url
    $raw = ""
    if (Test-Path $out) { $raw = Get-Content $out -Raw -Encoding UTF8 }
    $shape = ""
    $msg = ""
    try {
        $j = $raw | ConvertFrom-Json
        $msg = $j.msg
        $data = $j.data
        if ($null -eq $data) { $shape = "null" }
        elseif ($data -is [array]) { $shape = "array[" + $data.Count + "]" }
        else { $shape = (($data.PSObject.Properties.Name) -join '|') }
        if ($shape.Length -gt 60) { $shape = $shape.Substring(0, 60) }
    } catch {
        $shape = "非JSON:" + $raw.Substring(0, [Math]::Min(30, $raw.Length))
    }
    $results += [pscustomobject]@{ front = $u.front; call = "$($u.service)$($u.path)"; http = $code; code = $code; shape = $shape; msg = $msg }
}
$results | Sort-Object http, front | Format-Table -AutoSize -Wrap front, call, http, shape, msg | Out-String -Width 200
