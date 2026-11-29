# 通过 CDP 在页面里执行 JS，读取真实渲染状态
param([string]$expr)

$targets = (curl.exe -s --max-time 10 "http://127.0.0.1:9223/json") -join ''
$list = $targets | ConvertFrom-Json
$page = $list | Where-Object { $_.url -match '127\.0\.0\.1' } | Select-Object -First 1
if (-not $page) { Write-Output "NO_PAGE"; exit 1 }

$ws = New-Object System.Net.WebSockets.ClientWebSocket
$ct = [System.Threading.CancellationToken]::None
$ws.ConnectAsync([Uri]$page.webSocketDebuggerUrl, $ct).Wait()

$payload = @{ id = 1; method = 'Runtime.evaluate'; params = @{ expression = $expr; returnByValue = $true; awaitPromise = $true } } | ConvertTo-Json -Depth 6 -Compress
$bytes = [System.Text.Encoding]::UTF8.GetBytes($payload)
$ws.SendAsync([ArraySegment[byte]]::new($bytes), [System.Net.WebSockets.WebSocketMessageType]::Text, $true, $ct).Wait()

$buf = New-Object byte[] 65536
$sb = New-Object System.Text.StringBuilder
for ($i = 0; $i -lt 20; $i++) {
    $res = $ws.ReceiveAsync([ArraySegment[byte]]::new($buf), $ct).Result
    [void]$sb.Append([System.Text.Encoding]::UTF8.GetString($buf, 0, $res.Count))
    if ($res.EndOfMessage) { break }
}
$ws.Dispose()
$text = $sb.ToString()
try {
    $obj = $text | ConvertFrom-Json
    Write-Output $obj.result.result.value
} catch {
    Write-Output ("RAW: " + $text.Substring(0, [Math]::Min(400, $text.Length)))
}
