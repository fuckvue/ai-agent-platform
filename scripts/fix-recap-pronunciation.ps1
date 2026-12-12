$p = 'G:\北大青鸟\微服务代码2\trip_cloud_52\docs\面试-新凯来-复盘优化.md'
$c = [System.IO.File]::ReadAllText($p, [System.Text.Encoding]::UTF8)

# ---------- 1) 建议5 整段替换：改成"可忽略"的说明 ----------
$startMarker = '### 建议 5：术语发音含糊，影响可信度'
$endMarker = '## 3. 下一次面试的表达纪律（5 条）'
$s = $c.IndexOf($startMarker)
$e = $c.IndexOf($endMarker)
if ($s -ge 0 -and $e -gt $s) {
    $replacement = @'
### 建议 5（可忽略）：术语"错字"是转写误差，不是你的问题

复盘里出现的"Jason ARP C2.0""BN 25""夏凉裤""四吃吧"这类，**是语音识别转写的错字**，
不是口音问题，真人面试官不会记录这些——**这一条不用管**。

唯一还有价值的一点，是**电话面 / 视频面音质差时**的通用习惯：
- 术语第一次出现说全称（"BM25，就是关键词检索那套算法"），后面再简称；
- 说完一个术语停半拍，给自己留思考时间。

现场面试（面对面）不需要刻意处理。

'@
    $c = $c.Substring(0, $s) + $replacement + $c.Substring($e)
    Write-Output "建议5 已改为可忽略说明"
} else {
    Write-Output "建议5 锚点未匹配"
}

# ---------- 2) 表达纪律：把"术语"那条降级 ----------
$c = $c.Replace('3. **术语第一次出现说全称**，慢半拍。', '3. **电话面/嘈杂环境**下，术语第一次出现说全称；现场面不用刻意。')

# ---------- 3) 自检清单：去掉念三遍 ----------
$c = $c.Replace('- [ ] BM25、JSON-RPC、SSE、Agent、RPC 各念三遍', '- [ ] 电话面场景：BM25 / JSON-RPC / SSE 首现说全称（现场面可跳过）')

# ---------- 4) 结论：去掉"术语说不清" ----------
$c = $c.Replace(
    '> 模拟复盘说明：**你的技术叙事已经够用，掉分在"追问时漏掉那半句"和"术语说不清"**。',
    '> 模拟复盘说明：**你的技术叙事已经够用，唯一的掉分点是"追问时漏掉那半句"**。')
$c = $c.Replace(
    '> 前者靠背 after 段落，后者靠慢半拍 + 说全称。这两个都不需要新知识，今晚就能改。',
    '> （术语"错字"是转写误差，不是表达问题，不用管。）所以只需要做一件事：把第 2 节的 after 段落背下来。')

[System.IO.File]::WriteAllText($p, $c, (New-Object System.Text.UTF8Encoding($false)))
Write-Output ("大小: " + [math]::Round((Get-Item $p).Length / 1KB, 1) + " KB")
Write-Output ("仍含'念三遍': " + ($c -match '念三遍'))
Write-Output ("仍含'术语说不清': " + ($c -match '术语说不清'))
