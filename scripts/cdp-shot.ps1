# 用 CDP 在页面里先执行一段 JS，再截图保存（用于验证需要交互后才出现的状态）
param(
    [string]$expr = "",
    [string]$out = "",
    [int]$waitMs = 1500
)

$targets = (curl.exe -s --max-time 10 "http://127.0.0.1:9223/json") -join ''
$page = ($targets | ConvertFrom-Json) | Where-Object { $_.url -match '127\.0\.0\.1' } | Select-Object -First 1
if (-not $page) { Write-Output "NO_PAGE"; exit 1 }

$ws = New-Object System.Net.WebSockets.ClientWebSocket
$ct = [System.Threading.CancellationToken]::None
$ws.ConnectAsync([Uri]$page.webSocketDebuggerUrl, $ct).Wait()

function Send-Cdp($id, $method, $params) {
    $payload = @{ id = $id; method = $method; params = $params } | ConvertTo-Json -Depth 6 -Compress
    $bytes = [System.Text.Encoding]::UTF8.GetBytes($payload)
    $ws.SendAsync([ArraySegment[byte]]::new($bytes), [System.Net.WebSockets.WebSocketMessageType]::Text, $true, $ct).Wait()
}

$buf = New-Object byte[] 1048576
function Receive-Cdp() {
    $sb = New-Object System.Text.StringBuilder
    for ($i = 0; $i -lt 50; $i++) {
        $res = $ws.ReceiveAsync([ArraySegment[byte]]::new($buf), $ct).Result
        [void]$sb.Append([System.Text.Encoding]::UTF8.GetString($buf, 0, $res.Count))
        if ($res.EndOfMessage) { break }
    }
    return $sb.ToString()
}

if ($expr) {
    Send-Cdp 1 'Runtime.evaluate' @{ expression = $expr; returnByValue = $true; awaitPromise = $false }
    [void](Receive-Cdp)
    Start-Sleep -Milliseconds $waitMs
}

Send-Cdp 2 'Page.enable' @{}
[void](Receive-Cdp)
Start-Sleep -Milliseconds 300

Send-Cdp 3 'Page.captureScreenshot' @{ format = 'png'; captureBeyondViewport = $false }
for ($i = 0; $i -lt 6; $i++) {
    $msg = Receive-Cdp
    $obj = $null
    try { $obj = $msg | ConvertFrom-Json } catch { continue }
    if ($obj.id -eq 3 -and $obj.result.data) {
        [System.IO.File]::WriteAllBytes($out, [Convert]::FromBase64String($obj.result.data))
        Write-Output ("SAVED " + $out)
        break
    }
}
$ws.Dispose()
