$p = 'G:\北大青鸟\微服务代码2\trip_cloud_52\docs\resume\庄家栋简历.html'
$c = [System.IO.File]::ReadAllText($p, [System.Text.Encoding]::UTF8)

# ---------- 1) 个人优势：压缩技术栈、精通改熟练、扩充 AI ----------
$advStart = $c.IndexOf('<div class="adv">')
$advEnd = $c.IndexOf('</div>', $c.IndexOf('</p>', $c.LastIndexOf('工程习惯良好'))) 
if ($advStart -lt 0) { throw 'adv 未找到' }

# 用正则整体替换 adv 内部
$newAdv = @'
<div class="adv">
      <p>1、<b>6 年后端开发经验</b>，近 2 年聚焦 <b>AI 应用工程化</b>：能把大模型能力落成可运行、可运维的服务（Agent 编排 / MCP / RAG / 流式输出），具备从模型接入到生产交付的完整经验。</p>
      <p>2、<b>熟练</b> Java、Spring Boot、Spring Cloud Alibaba（Nacos / Gateway / OpenFeign）、MyBatis-Plus；熟悉微服务拆分与治理（注册配置、网关路由与鉴权、限流降级），能独立完成接口设计与 MySQL 优化。</p>
      <p>3、<b>AI 工程能力</b>：熟悉 Function Calling / ReAct 多轮编排与<b>工具治理</b>（权限分级、人工审批、超时重试、幂等缓存、调用可观测）；做过 RAG 混合检索（向量 + BM25 融合、引用可回溯）与知识库导入（PDF / Word / URL / 整站批量）；按 JSON-RPC 2.0 实现过 <b>MCP Server</b>（兼容 Streamable HTTP 与 SSE，官方 SDK 互通验证）；熟悉 SSE 流式输出、NL2SQL、Skill 化，日常用 CodeAgent / DeepSeek / GLM 协同开发。</p>
      <p>4、<b>熟练</b> Redis、MongoDB、Elasticsearch、Docker / Docker Compose；了解 Netty、MQTT、Kafka；工程习惯：单元测试、全局异常处理、健康检查、容器化交付。</p>
    </div>
'@
$c = [regex]::Replace($c, '(?s)<div class="adv">.*?</div>', $newAdv.TrimEnd(), 1)

# ---------- 2) 旅游项目：日期改 2020.07-2020.12，移动到项目末尾 ----------
$m = [regex]::Match($c, '(?s)    <div class="prj">\s*<div class="prj-head">\s*<span class="nm">旅游电商平台.*?</ul>\s*</div>\s*')
if (-not $m.Success) { throw '旅游项目块未找到' }
$block = $m.Value
$c = $c.Remove($m.Index, $m.Length)

$block = $block.Replace('<span class="date">2024.11-2025.03</span>', '<span class="date">2020.07-2020.12</span>')

# 插到「教育经历」之前
$anchor = '    <div class="sec-title" style="margin-top:2.5mm">教育经历</div>'
if ($c -notmatch [regex]::Escape($anchor)) { throw '教育经历锚点未找到' }
$c = $c.Replace($anchor, $block + $anchor)

[System.IO.File]::WriteAllText($p, $c, (New-Object System.Text.UTF8Encoding($false)))

Write-Output ("精通 残留: " + ([regex]::Matches($c, '精通')).Count)
Write-Output ("旅游日期: " + ($c -match '2020\.07-2020\.12'))
Write-Output ("AI 段落数: " + (($c.Substring($c.IndexOf('class="adv"'), 1200)) -match 'AI 工程能力'))
