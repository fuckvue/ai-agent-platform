$p = 'G:\北大青鸟\微服务代码2\trip_cloud_52\docs\resume\庄家栋简历.html'
$c = [System.IO.File]::ReadAllText($p, [System.Text.Encoding]::UTF8)

# ---------------- 1) 软通动力：业绩按项目倒序，与项目经历一一对应 ----------------
$job1 = @'
    <div class="job">
      <div class="job-head">
        <span class="co">深圳软通动力信息技术有限公司</span>
        <span class="role">java开发工程师</span>
        <span class="date">2024.03-至今</span>
      </div>
      <div class="label">内容：</div>
      <ul>
        <li>车云运维方向 Java 服务的开发与维护，参与需求评审、方案设计与接口联调；</li>
      </ul>
      <div class="label">业绩：</div>
      <ul>
        <li>主导<b>车载问题定位智能体</b>落地，把文档检索、日志抓取与工具编排做成一次问答，服务一线测试与项目 PM；</li>
        <li>负责车厂车云部件 <b>OTA、远控、时间同步</b>的开发与改进，覆盖<b>百万量级车辆</b>的升级与远程控制；</li>
        <li>支撑销售中台 <b>3 个核心看板</b>与数据可视化后台，用 Redis 缓存热点指标降低重复查询压力；</li>
        <li>兼职 AE，具备厂家售后现场支持经验，能独立定位车端与云端联调问题。</li>
      </ul>
    </div>

'@

# ---------------- 2) 先进微电子：改为 ASM 循环智慧回收系统，对应 ASM 项目 ----------------
$job2 = @'
    <div class="job">
      <div class="job-head">
        <span class="co">深圳先进微电子科技有限公司</span>
        <span class="role">Java</span>
        <span class="date">2020.12-2023.12</span>
      </div>
      <ul>
        <li>负责 <b>ASM 循环智慧回收系统</b>的进销存、拆解班组模块开发与维护，日均处理<b>上千条生产数据</b>；</li>
        <li>按日/月/季度统计库存、工单与进出车辆数据并生成报表；配合测试完成模块验证与问题定位。</li>
      </ul>
    </div>

'@

# ---------------- 3) 易宝：与旅游电商平台对应，删掉括号注释 ----------------
$job3 = @'
    <div class="job">
      <div class="job-head">
        <span class="co">易宝信息技术有限公司</span>
        <span class="role">Java</span>
        <span class="date">2020.07-2020.12</span>
      </div>
      <ul>
        <li>负责内容平台架构设计与核心模块开发，主导单体到<b>微服务拆分</b>与多存储选型（MySQL / MongoDB / Elasticsearch）；</li>
        <li>设计并优化数据库结构，统一由网关对外收口，补齐运营后台与权限体系。</li>
      </ul>
    </div>

'@

$m1 = [regex]::Match($c, '(?s)    <div class="job">\s*<div class="job-head">\s*<span class="co">深圳软通动力.*?</ul>\s*</div>\s*')
$m2 = [regex]::Match($c, '(?s)    <div class="job">\s*<div class="job-head">\s*<span class="co">深圳先进微电子.*?</ul>\s*</div>\s*')
$m3 = [regex]::Match($c, '(?s)    <div class="job">\s*<div class="job-head">\s*<span class="co">易宝信息技术.*?</ul>\s*</div>\s*')

if (-not $m1.Success -or -not $m2.Success -or -not $m3.Success) {
    throw "工作经历块匹配失败: $($m1.Success) $($m2.Success) $($m3.Success)"
}

# 从后往前替换，避免索引位移
$c = $c.Remove($m3.Index, $m3.Length).Insert($m3.Index, $job3)
$c = $c.Remove($m2.Index, $m2.Length).Insert($m2.Index, $job2)
$c = $c.Remove($m1.Index, $m1.Length).Insert($m1.Index, $job1)

[System.IO.File]::WriteAllText($p, $c, (New-Object System.Text.UTF8Encoding($false)))

Write-Output ("软通含智能体: " + ($c -match '主导<b>车载问题定位智能体'))
Write-Output ("先进微含 ASM: " + ($c -match 'ASM 循环智慧回收系统'))
Write-Output ("括号注释残留: " + ([regex]::Matches($c, '（对应').Count))
Write-Output ("MES 残留: " + ([regex]::Matches($c, 'MES').Count))
