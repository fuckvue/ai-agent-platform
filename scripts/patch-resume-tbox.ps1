$p = 'G:\北大青鸟\微服务代码2\trip_cloud_52\docs\resume\庄家栋简历.html'
$c = [System.IO.File]::ReadAllText($p, [System.Text.Encoding]::UTF8)

# ---------- 1) TBOX 项目：改成车端 OTA（C/C++）真实内容，去掉 Netty 长连接 ----------
$newPrj = @'
    <div class="prj">
      <div class="prj-head">
        <span class="nm">华为终端 TBOX / 鸿蒙智行车云车载运维平台</span>
        <span class="role">车端 OTA 开发</span>
        <span class="date">2024.07-至今</span>
      </div>
      <ul>
        <li><b>TBOX 侧 OTA 开发（C/C++）</b>：负责<b>部件刷写升级、TBOX 自升级、一车一授权</b>的设计与开发，覆盖百万量级车辆的升级与远程控制场景；</li>
        <li><b>业务互斥机制</b>：OTA 与远控业务（<b>哨兵模式、宠物模式</b>等新功能）并行时做互斥与排队，避免升级过程中执行远控导致刷写异常；</li>
        <li><b>线上问题定位</b>：处理<b>救援模式卡顿</b>、升级失败重试与回滚、车云版本集成升级等问题，制定可靠性测试规范并推动整改闭环；</li>
        <li>负责车端与云平台联调排障，兼职 AE 支持厂家售后现场问题定位。</li>
      </ul>
    </div>

'@
$m = [regex]::Match($c, '(?s)    <div class="prj">\s*<div class="prj-head">\s*<span class="nm">华为终端 TBOX.*?</ul>\s*</div>\s*')
if (-not $m.Success) { throw 'TBOX 项目块未匹配' }
$c = $c.Remove($m.Index, $m.Length).Insert($m.Index, $newPrj)

# ---------- 2) 工作经历软通：OTA 表述改成 TBOX 侧，去掉时间同步 ----------
$c = $c.Replace('负责车厂车云部件 <b>OTA、远控、时间同步</b>的开发与改进，覆盖<b>百万量级车辆</b>的升级与远程控制；',
                '负责 TBOX 侧 <b>OTA（部件刷写、自升级、一车一授权）</b>与远控业务互斥的设计开发，覆盖<b>百万量级车辆</b>；')

# ---------- 3) 个人优势：补 C/C++ 车端，去掉 Netty ----------
$c = $c.Replace('<b>熟练</b> Redis、MongoDB、Elasticsearch、Docker / Docker Compose；了解 Netty、MQTT、Kafka；',
                '<b>熟练</b> Redis、MongoDB、Elasticsearch、Docker / Docker Compose；<b>熟悉 C/C++ 车端开发</b>（TBOX OTA 刷写、自升级、授权）；了解 MQTT、Kafka；')

[System.IO.File]::WriteAllText($p, $c, (New-Object System.Text.UTF8Encoding($false)))

Write-Output ("含部件刷写: " + ($c -match '部件刷写升级'))
Write-Output ("含一车一授权: " + ($c -match '一车一授权'))
Write-Output ("含救援模式: " + ($c -match '救援模式卡顿'))
Write-Output ("Netty 残留: " + ([regex]::Matches($c, 'Netty').Count))
Write-Output ("时间同步残留: " + ([regex]::Matches($c, '时间同步').Count))
