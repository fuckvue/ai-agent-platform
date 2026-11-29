$p = 'G:\北大青鸟\微服务代码2\trip_cloud_52\docs\resume\庄家栋简历.html'
$c = [System.IO.File]::ReadAllText($p, [System.Text.Encoding]::UTF8)

# ---------- 1) 个人优势：补分布式/微服务工程经验，语气更像"高手" ----------
$newAdv = @'
<div class="adv">
      <p>1、<b>6 年后端开发经验</b>，近 2 年主导 <b>AI 应用工程化</b>落地：把大模型能力做成可运行、可运维的服务（Agent 编排 / MCP / RAG / 流式输出），从模型接入一路做到生产交付。</p>
      <p>2、<b>熟悉分布式架构与微服务组件</b>（Nacos 注册配置、Gateway 路由与鉴权、OpenFeign、Sentinel 限流降级），在<b>服务调度、配置管理、限流熔断</b>方面有丰富的工程经验；熟练 Java、Spring Boot、MyBatis-Plus，能独立完成领域拆分、接口设计与 MySQL 优化。</p>
      <p>3、<b>AI 工程能力</b>：熟悉 Function Calling / ReAct 多轮编排与<b>工具治理</b>（权限分级、人工审批、超时重试、幂等缓存、调用可观测）；做过 RAG 混合检索（向量 + BM25 融合、引用可回溯）与知识库导入（PDF / Word / URL / 整站批量）；按 JSON-RPC 2.0 实现过 <b>MCP Server</b>（兼容 Streamable HTTP 与 SSE，官方 SDK 互通验证）；熟悉 SSE 流式输出、NL2SQL、Skill 化，日常用 CodeAgent / DeepSeek / GLM 协同开发。</p>
      <p>4、<b>熟练</b> Redis、MongoDB、Elasticsearch、Docker / Docker Compose；了解 Netty、MQTT、Kafka；工程习惯：单元测试、全局异常处理、健康检查、容器化交付。</p>
    </div>
'@
$c = [regex]::Replace($c, '(?s)<div class="adv">.*?</div>', $newAdv.TrimEnd(), 1)

# ---------- 2) 旅游项目：概括写法，去掉具体等级数字 ----------
$newPrj = @'
    <div class="prj">
      <div class="prj-head">
        <span class="nm">旅游电商平台（Spring Cloud 微服务 · 二次开发）</span>
        <span class="role">Java 开发</span>
        <span class="date">2020.07-2020.12</span>
      </div>
      <ul>
        <li><b>微服务拆分</b>：主导内容平台从单体拆分为内容 / 评论 / 检索 / 用户四类服务，按数据特征选型 MySQL、MongoDB、Elasticsearch，统一由网关对外收口；</li>
        <li><b>权限与后台</b>：设计基于用户等级的三级权限模型（管理员 / 运营 / 普通用户），在网关层做统一鉴权、业务层兜底，并补齐运营后台（个人设置、内容与评论管理）；</li>
        <li><b>线上问题治理</b>：定位并修复数据缺失导致页面白屏、检索索引缺失导致搜索为空、分页参数在服务调用中丢失等多类线上问题，沉淀排查方法。</li>
      </ul>
    </div>

'@
$c = [regex]::Replace($c, '(?s)    <div class="prj">\s*<div class="prj-head">\s*<span class="nm">旅游电商平台.*?</ul>\s*</div>\s*', $newPrj, 1)

[System.IO.File]::WriteAllText($p, $c, (New-Object System.Text.UTF8Encoding($false)))
Write-Output ("含分布式架构: " + ($c -match '熟悉分布式架构与微服务组件'))
Write-Output ("含限流熔断: " + ($c -match '限流熔断'))
Write-Output ("残留 1000/11 数字: " + ($c -match '≥1000|≥11'))
