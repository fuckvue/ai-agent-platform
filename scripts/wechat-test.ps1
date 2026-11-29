param(
    [string]$BaseUrl = "http://127.0.0.1:8080",
    [string]$Token = "testtoken",
    [string]$OpenId = "oUser_001",
    [string]$Content = "E1041 怎么处理"
)

$ErrorActionPreference = "Stop"

function New-Signature($token, $timestamp, $nonce) {
    $arr = @($token, $timestamp, $nonce) | Sort-Object
    $sha = [System.Security.Cryptography.SHA1]::Create()
    $bytes = $sha.ComputeHash([Text.Encoding]::UTF8.GetBytes(($arr -join '')))
    return ($bytes | ForEach-Object { $_.ToString('x2') }) -join ''
}

$ts = [DateTimeOffset]::UtcNow.ToUnixTimeSeconds().ToString()
$nonce = [string](Get-Random -Minimum 100000 -Maximum 999999)
$sig = New-Signature $Token $ts $nonce

Write-Host "[1] 签名校验" -ForegroundColor Cyan
$verifyUrl = "$BaseUrl/wechat/mp?signature=$sig" + "&timestamp=$ts" + "&nonce=$nonce" + "&echostr=hello-wechat"
$verify = curl.exe -s --max-time 10 $verifyUrl
Write-Host "    echostr 回显: $verify"

Write-Host "[2] 发一条文本消息（关注入口耗时）" -ForegroundColor Cyan
$msgId = [string](Get-Random -Minimum 1000000 -Maximum 9999999)
$parts = @(
    '<xml>',
    '<ToUserName><![CDATA[gh_test]]></ToUserName>',
    "<FromUserName><![CDATA[$OpenId]]></FromUserName>",
    "<CreateTime>$ts</CreateTime>",
    '<MsgType><![CDATA[text]]></MsgType>',
    "<Content><![CDATA[$Content]]></Content>",
    "<MsgId>$msgId</MsgId>",
    '</xml>'
)
$xmlText = $parts -join ''
$xmlPath = Join-Path $env:TEMP ("wx-" + $msgId + ".xml")
[System.IO.File]::WriteAllText($xmlPath, $xmlText, (New-Object System.Text.UTF8Encoding($false)))

$postUrl = "$BaseUrl/wechat/mp?signature=$sig" + "&timestamp=$ts" + "&nonce=$nonce"
$sw = [Diagnostics.Stopwatch]::StartNew()
$resp = curl.exe -s --max-time 10 -X POST -H "Content-Type: text/xml" --data-binary "@$xmlPath" $postUrl
$sw.Stop()
Write-Host "    入口耗时: $($sw.ElapsedMilliseconds)ms  返回: '$resp'（空串=不被动回复，答案走客服消息）"

Write-Host "[3] 3 秒后查推送内容" -ForegroundColor Cyan
Start-Sleep -Seconds 3
$mid = curl.exe -s --max-time 10 "$BaseUrl/wechat/mp/last?openid=$OpenId"
Write-Host "    $mid"

Write-Host "[4] 15 秒后查推送内容" -ForegroundColor Cyan
Start-Sleep -Seconds 12
$reply = curl.exe -s --max-time 10 "$BaseUrl/wechat/mp/last?openid=$OpenId"
$head = ($reply -split "`n") | Select-Object -First 8
Write-Host ($head -join "`n    ")

Write-Host "[5] 重复 MsgId（验证去重）" -ForegroundColor Cyan
$dup = curl.exe -s --max-time 10 -X POST -H "Content-Type: text/xml" --data-binary "@$xmlPath" $postUrl
Write-Host "    返回: '$dup'（服务端日志应出现「重复消息已忽略」）"

Write-Host "[6] 状态" -ForegroundColor Cyan
$status = curl.exe -s --max-time 10 "$BaseUrl/wechat/mp/status"
Write-Host "    $status"
