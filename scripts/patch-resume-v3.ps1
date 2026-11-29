$p = 'G:\北大青鸟\微服务代码2\trip_cloud_52\docs\resume\庄家栋简历.html'
$c = [System.IO.File]::ReadAllText($p, [System.Text.Encoding]::UTF8)

$newPrj = @'
    <div class="prj">
      <div class="prj-head">
        <span class="nm">车载问题定位智能体（Agent + MCP + RAG）</span>
        <span class="role">AI 应用工程师</span>
        <span class="date">2024.10-至今</span>
      </div>
      <div class="stack"><b>场景：</b>面向 TBOX / OTA 车云运维，服务一线测试、研发工程师与项目 PM——把「翻文档、跨系统查日志、人工拼结论」的排障过程，做成一次问答。</div>
      <ul>
        <li><b>问题定位</b>：车云文档、OTA 规范、历史工单统一清洗切块入知识库，768 维向量 + BM25 加权融合（0.65/0.35）检索，命中即引用原文，结论可回溯；</li>
        <li><b>日志与报文抓取</b>：把 <b>CAN 日志、实车日志、网络报文</b>的拉取与解析做成工具（按车架号 / 时间段 / 模块取），一次对话内完成「定位问题 → 取日志 → 给结论」；</li>
        <li><b>多工具编排</b>：ReAct「模型 → 工具 → 模型」循环（上限 6 轮）+ 单轮/总量预算，统一注册 6 类工具，Agent 与 MCP 共用同一份工具定义；token 级 SSE 流式输出，模型异常自动降级规则引擎；</li>
        <li><b>MCP 标准化接入</b>：按 JSON-RPC 2.0 实现 MCP Server（initialize 协商、tools / resources / prompts、会话管理），兼容 Streamable HTTP 与 SSE，已用官方 SDK 客户端互通验证；</li>
        <li><b>治理与安全</b>：工具三级权限 + 租户隔离、写操作人工审批（HITL）、注入 / PII 护栏、会话与审批单 Redis 持久化；调用落库统计成功率 / 耗时 / 失败排行；</li>
        <li><b>交付与运维</b>：语料、工具、人设全配置化，领域运行时热切换；H2 与 MySQL 双 profile；公网演示保护；Docker 多阶段构建 + CI，单机一条命令启动。</li>
      </ul>
      <div class="result"><b>成果：</b>一线测试和 PM 不用再跨多个系统翻资料、追日志，常见问题一次问答定位（单次 4~10s、4~6 次工具调用）；同一骨架还支撑文档问答与数据统计（NL2SQL）两类场景。</div>
    </div>

'@

$m = [regex]::Match($c, '(?s)    <div class="prj">\s*<div class="prj-head">\s*<span class="nm">AI 智能体平台.*?</div>\s*(?=    <div class="prj">)')
if (-not $m.Success) { throw 'AI 项目块未匹配到' }
$c = $c.Remove($m.Index, $m.Length).Insert($m.Index, $newPrj)

# 个人优势第一句点明方向
$c = $c.Replace('近 2 年主导 <b>AI 应用工程化</b>落地', '近 2 年主导<b>车载问题定位方向</b>的 AI 应用工程化落地')

[System.IO.File]::WriteAllText($p, $c, (New-Object System.Text.UTF8Encoding($false)))
Write-Output ("含场景行: " + ($c -match '面向 TBOX / OTA 车云运维'))
Write-Output ("含 CAN 日志: " + ($c -match 'CAN 日志、实车日志、网络报文'))
Write-Output ("旧标题残留: " + ($c -match 'AI 智能体平台（Agent'))
