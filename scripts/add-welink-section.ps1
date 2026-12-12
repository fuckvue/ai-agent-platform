$p = 'G:\北大青鸟\微服务代码2\trip_cloud_52\docs\面试-新凯来-最终版.md'
$c = [System.IO.File]::ReadAllText($p, [System.Text.Encoding]::UTF8)

$anchor = '### 和"直接用 ChatGPT"的区别（这题经常被问）'
$idx = $c.IndexOf($anchor)
if ($idx -lt 0) { throw '找不到锚点' }

$new = @'
### 接入方式：内部 IM 机器人（WeLink）

> 除了 Web 页面，这套还接进了内部的聊天工具（WeLink），做成一个机器人插件。
>
> 测试同学遇到问题，不用登系统、不用切工具，直接在群里 @ 机器人或者私聊问一句"E1041 怎么处理""这台车升级到哪了"。机器人调的是**同一套工具和同一套权限**——查故障码库、车辆版本、升级任务、知识库，几十秒内给初步结论，并且会说清这个问题该找哪个方向的开发：车端升级、云端下发、还是网络侧。
>
> 这样有两个好处：一是**问题在群里就完成了初筛**，不用先拉人再解释；二是**减少找错人**的来回，测试和 PM 都能看到进展。
>
> 技术上没另起一套：机器人只负责消息收发和会话映射（群 ID + 用户 ID 映射到会话 ID），业务逻辑复用同一个对话接口，所以 Web 端和 IM 端行为是一致的。

'@

$c = $c.Substring(0, $idx) + $new + $c.Substring($idx)
[System.IO.File]::WriteAllText($p, $c, (New-Object System.Text.UTF8Encoding($false)))
Write-Output ("已插入 WeLink 段落，大小: " + [math]::Round((Get-Item $p).Length / 1KB, 1) + " KB")
