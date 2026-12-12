$dir = 'G:\北大青鸟\微服务代码2\trip_cloud_52\docs\resume'
$src = "$dir\庄家栋简历.html"
$c = [System.IO.File]::ReadAllText($src, [System.Text.Encoding]::UTF8)
$headEnd = $c.IndexOf('<body>')
if ($headEnd -lt 0) { throw '找不到 body' }
$head = $c.Substring(0, $headEnd + 6)

$body = @'
<div class="page">
  <div class="hd">
    <div class="name">庄家栋</div>
    <div class="row1">
      <span>男</span>
      <span>15602909106</span>
      <span>790327215@qq.com</span>
    </div>
    <div class="row2">6年工作经验 &nbsp;|&nbsp; 求职意向：Java 开发工程师（企业财务 / ERP 方向） &nbsp;|&nbsp; 期望城市：深圳</div>
    <img class="photo" src="photo.png" alt="photo">
  </div>

  <div class="body">
    <div class="sec-title">个人优势</div>
    <div class="adv">
      <p>1、<b>6 年 Java 后端</b>，做过制造业进销存与工单系统（物料、库存、拆解单）、车云设备管理、内容平台；熟悉<b>单据流转、库存扣减、状态机与统计对账</b>这类业务系统的建模与实现，能独立完成从需求到上线。</p>
      <p>2、<b>分布式与微服务</b>：Spring Cloud Alibaba（Nacos 注册配置、OpenFeign、Sentinel 限流降级）、Gateway 统一路由与鉴权、Redis 分布式会话与幂等控制、MQ 异步解耦；<b>了解 Seata AT / TCC / SAGA / XA 四种模式的适用场景与补偿设计</b>，以及基于 MQ 的最终一致性方案。</p>
      <p>3、<b>数据与集成</b>：熟练 MySQL（索引设计、慢查询优化、分页与统计查询），熟悉 Redis、MongoDB、Elasticsearch；做过后台系统与业务接口的 HTTP / REST 集成，了解 WebService（SOAP）与 RPC 调用的差异与适用边界，了解 Oracle 与 MySQL 的语法差异。</p>
      <p>4、<b>前端与交付</b>：能用 Vue2 + jQuery 独立完成管理后台页面（列表、表单、弹窗、分页），配合后端联调；熟悉 Docker / Docker Compose 容器化部署与健康检查，<b>了解 K8s 的部署模型与基本概念</b>（生产使用 Compose），熟悉 Git 分支与构建流程。</p>
      <p>5、<b>AI 提效</b>：搭建过 Agent 平台（RAG 检索、MCP 工具协议、工具治理、评测体系），日常用 AI 工具做需求拆解、代码生成与代码评审，能把这套方法带到团队里。</p>
    </div>

    <div class="sec-title" style="margin-top:6mm">工作经历</div>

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
        <li>负责 TBOX 侧 <b>OTA（部件刷写、自升级、一车一授权）</b>与远控业务互斥的设计开发，覆盖百万量级设备，<b>通过单据状态机与幂等控制保证升级任务不重复下发</b>；</li>
        <li>支撑销售中台 <b>3 个核心看板</b>与数据可视化后台，用 Redis 缓存热点指标、按周期汇总统计，降低重复查询压力；</li>
        <li>主导<b>车载问题定位智能体</b>落地，把文档检索、日志查询与工具编排做成一次问答，服务一线测试与项目 PM，验证了 AI 在内部工具提效上的可行性。</li>
      </ul>
    </div>

    <div class="job">
      <div class="job-head">
        <span class="co">深圳先进微电子科技有限公司（ASMPT）</span>
        <span class="role">Java</span>
        <span class="date">2020.12-2023.12</span>
      </div>
      <ul>
        <li>负责 <b>ASM 循环智慧回收系统</b>的进销存与拆解班组模块：物料、库存、拆解工单的<b>单据流转、状态变更与库存扣减</b>，日均处理上千条业务数据；</li>
        <li>按日 / 月 / 季度输出库存、工单、进出车辆统计报表，支撑运营<b>盘点与对账</b>，报表口径按业务部门需求迭代；</li>
        <li>参与模块验证与线上问题定位，处理单据状态不一致、重复提交等数据问题。</li>
      </ul>
    </div>

    <div class="job">
      <div class="job-head">
        <span class="co">易宝信息技术有限公司</span>
        <span class="role">Java</span>
        <span class="date">2020.07-2020.12</span>
      </div>
      <ul>
        <li>负责内容平台架构设计与核心模块开发，主导单体到<b>微服务拆分</b>与多存储选型（MySQL / MongoDB / Elasticsearch）；</li>
        <li>设计并优化数据库结构，接口统一由网关对外收口，补齐运营后台与权限体系。</li>
      </ul>
    </div>
  </div>
</div>

<div class="page">
  <div class="body" style="padding-top:5mm">
    <div class="sec-title">项目经历</div>

    <div class="prj">
      <div class="prj-head">
        <span class="nm">ASM 循环智慧回收管理系统（进销存 / 工单）</span>
        <span class="role">Java 开发</span>
        <span class="date">2021.06-2023.12</span>
      </div>
      <div class="stack"><b>技术栈：</b>Spring、SpringMVC、MyBatis、MySQL、Redis、Vue2 / ElementUI</div>
      <ul>
        <li><b>业务建模</b>：设备进厂 → 拆解 → 检测 → 入库 → 出库，全流程用状态机约束，每一步留操作痕迹，保证可追溯；</li>
        <li><b>库存与单据一致性</b>：入库、出库、拆解三类单据共享库存，用数据库事务保证扣减原子性，配合幂等键避免重复提交；</li>
        <li><b>统计报表</b>：按日 / 月 / 季度、按班组与部件类型输出库存与工单报表，支撑盘点与对账，口径变更时按版本迭代查询逻辑。</li>
      </ul>
    </div>

    <div class="prj">
      <div class="prj-head">
        <span class="nm">车载部件运维平台（OTA / 设备管理）</span>
        <span class="role">车端 OTA 开发</span>
        <span class="date">2024.07-至今</span>
      </div>
      <div class="stack"><b>背景：</b>供华为终端、引望（原车 BU）使用的车载部件运维平台。</div>
      <ul>
        <li><b>任务与状态管理</b>：TBOX 侧 OTA（部件刷写、自升级、一车一授权）与远控业务互斥，用任务状态机 + 互斥锁保证同一台车不并行执行冲突任务；</li>
        <li><b>批量与一致性</b>：百万量级设备分批灰度下发，升级任务按批次推进、失败重试与回滚，重复请求靠幂等键去重；</li>
        <li><b>问题定位</b>：处理救援模式卡顿、升级失败回滚、车云版本集成等问题，制定可靠性测试规范并推动整改闭环。</li>
      </ul>
    </div>

    <div class="prj">
      <div class="prj-head">
        <span class="nm">旅游电商平台（Spring Cloud 微服务 · 二次开发）</span>
        <span class="role">Java 开发</span>
        <span class="date">2020.07-2020.12</span>
      </div>
      <ul>
        <li><b>微服务拆分</b>：主导内容平台从单体拆分为内容 / 评论 / 检索 / 用户四类服务，按数据特征选型 MySQL、MongoDB、Elasticsearch，统一由网关对外收口；</li>
        <li><b>权限与后台</b>：设计基于用户等级的三级权限模型（管理员 / 运营 / 普通用户），网关层统一鉴权 + 业务层兜底，补齐运营后台（个人设置、内容与评论管理）；</li>
        <li><b>一致性处理</b>：跨服务写操作采用「本地事务 + 补偿」的思路，关键动作幂等，避免网络重试导致重复数据；定位并修复数据缺失、索引缺失、参数丢失等多类线上问题。</li>
      </ul>
    </div>

    <div class="prj">
      <div class="prj-head">
        <span class="nm">车载问题定位智能体（Agent + MCP + RAG）</span>
        <span class="role">AI 应用工程师</span>
        <span class="date">2024.10-至今</span>
      </div>
      <ul>
        <li><b>知识检索</b>：文档清洗切块入知识库，向量 + BM25 混合检索（0.65/0.35），命中即引用原文、结论可回溯；</li>
        <li><b>工具编排与治理</b>：ReAct 多轮循环（上限 6 轮）+ 工具预算，工具三级权限、写操作人工审批、超时与幂等缓存，调用耗时与成功率落库；</li>
        <li><b>MCP 标准化接入</b>：按 JSON-RPC 2.0 实现 MCP Server（tools / resources / prompts），兼容 Streamable HTTP 与 SSE，已用官方 SDK 客户端互通验证。</li>
      </ul>
    </div>

    <div class="sec-title" style="margin-top:2.5mm">教育经历</div>
    <div class="edu-row">
      <span class="school">深圳大学</span>
      <span>本科</span>
      <span style="margin-left:6mm">汽车服务工程</span>
      <span class="date">2016-2020</span>
    </div>

    <div class="cert-row" style="margin-top:2mm;font-size:9.6pt;color:#555">
      <span>资格证书：大学英语四级　·　驾驶证 C1</span>
    </div>
  </div>
</div>

</body>
</html>
'@

$out = $head + $body
$dst = "$dir\庄家栋简历-HKC.html"
[System.IO.File]::WriteAllText($dst, $out, (New-Object System.Text.UTF8Encoding($false)))
Write-Output ("生成: " + $dst)
Write-Output ("大小: " + [math]::Round((Get-Item $dst).Length / 1KB, 1) + " KB")
