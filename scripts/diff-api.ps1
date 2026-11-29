# 对比：前端调用的路径 vs 后端已有的映射
$base = "G:\北大青鸟\微服务代码2\trip_cloud_52"

# 1) 后端映射
$maps = @{}
Get-ChildItem "$base\trip-modules" -Recurse -Include *Controller.java -File | ForEach-Object {
    $c = [System.IO.File]::ReadAllText($_.FullName, [System.Text.Encoding]::UTF8)
    $cls = ''
    if ($c -match '@RequestMapping\("([^"]+)"\)') { $cls = $matches[1] }
    $mod = $_.FullName -replace [regex]::Escape($base), ''
    $svc = if ($mod -match 'server-(\w+)-\d+') { $matches[1] } else { 'other' }
    foreach ($m in [regex]::Matches($c, '@(Get|Post|Put|Delete)Mapping\("?([^"\)]*)"?\)')) {
        $p = $cls + $m.Groups[2].Value
        $p = $p -replace '/+', '/'
        if ($p -eq '') { $p = '/' }
        if (-not $maps.ContainsKey($svc)) { $maps[$svc] = @() }
        $maps[$svc] += $p
    }
}
Write-Host "=== 后端接口数 ==="
$maps.Keys | ForEach-Object { "  {0,-12} {1}" -f $_, $maps[$_].Count }

# 2) 前端调用
$dirs = @(
    @{ name = "site"; path = "$base\trip-website-80\src\main\webapp" },
    @{ name = "mgr";  path = "$base\trip-mgr-website-82\src\main\webapp" }
)
$calls = @()
foreach ($d in $dirs) {
    Get-ChildItem $d.path -Recurse -Include *.js -File -ErrorAction SilentlyContinue | ForEach-Object {
        $c = [System.IO.File]::ReadAllText($_.FullName, [System.Text.Encoding]::UTF8)
        foreach ($m in [regex]::Matches($c, 'ajax(?:Get|Post|Request)\(\s*"(\w+)"\s*,\s*"([^"]+)"')) {
            $calls += [pscustomobject]@{ front = $d.name; svc = $m.Groups[1].Value; path = $m.Groups[2].Value }
        }
        foreach ($m in [regex]::Matches($c, 'getServiceUrl\("(\w+)"\)\s*\+\s*"([^"]+)"')) {
            $calls += [pscustomobject]@{ front = $d.name; svc = $m.Groups[1].Value; path = $m.Groups[2].Value }
        }
    }
}

Write-Host "`n=== 前端调用但后端没有对应映射 ==="
$missing = @()
foreach ($c in ($calls | Sort-Object svc, path -Unique)) {
    $p = $c.path -replace '\?.*$', ''
    $p = $p -replace '\+.*$', ''
    $p = $p -replace '/\s*$', ''
    if (-not $p) { continue }
    $svcs = @()
    switch ($c.svc) {
        'article' { $svcs = @('article') }
        'comment' { $svcs = @('comment') }
        'users'   { $svcs = @('user') }
        'search'  { $svcs = @('search') }
        'data'    { $svcs = @('data') }
        default   { $svcs = @($c.svc) }
    }
    $found = $false
    foreach ($s in $svcs) {
        if ($maps.ContainsKey($s)) {
            foreach ($mp in $maps[$s]) {
                $a = $mp -replace '/\{[^}]+\}', '/'
                if ($a -eq $p -or $a -eq ($p + '/') -or $a.StartsWith($p)) { $found = $true; break }
            }
        }
        if ($found) { break }
    }
    if (-not $found) { $missing += [pscustomobject]@{ front = $c.front; call = "$($c.svc)$p" } }
}
$missing | Sort-Object front, call -Unique | Format-Table -AutoSize | Out-String -Width 120
