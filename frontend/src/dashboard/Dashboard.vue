<script setup>
import { computed, onMounted, ref } from 'vue'

const summary = ref(null)
const loading = ref(false)
const error = ref('')
const hours = ref(24)
const tenant = ref(localStorage.getItem('ai_tenant') || 'default')

const data = computed(() => summary.value?.data || {})
const evaluation = computed(() => summary.value?.evaluation || {})
const security = computed(() => summary.value?.security || {})
const runtime = computed(() => summary.value?.runtime || {})
const lastRun = computed(() => evaluation.value.lastRun || {})
const lastRunDate = computed(() => lastRun.value.finishedAt ? new Date(lastRun.value.finishedAt).toLocaleString('zh-CN') : '尚未执行')
const generatedAt = computed(() => summary.value?.generatedAt ? new Date(summary.value.generatedAt).toLocaleString('zh-CN') : '')
const toolRows = computed(() => data.value.toolMetrics?.byTool || [])
const failures = computed(() => data.value.toolMetrics?.recentFailures || [])
const history = computed(() => evaluation.value.history || [])
const evaluating = ref(false)

async function load() {
  loading.value = true
  error.value = ''
  try {
    const response = await fetch(`/ai/dashboard/summary?hours=${hours.value}`, {
      headers: { 'X-Tenant-Id': tenant.value }
    })
    const body = await response.json()
    if (!response.ok || body.code !== 200) throw new Error(body.msg || `请求失败（${response.status}）`)
    summary.value = body.data
  } catch (e) {
    error.value = e.message || '无法加载 Dashboard 数据'
  } finally {
    loading.value = false
  }
}

async function runEvaluation() {
  evaluating.value = true
  error.value = ''
  try {
    const response = await fetch('/ai/eval/run?limit=0', {
      method: 'POST',
      headers: { 'X-Tenant-Id': tenant.value }
    })
    const body = await response.json()
    if (!response.ok || body.code !== 200) throw new Error(body.msg || `评测失败（${response.status}）`)
    await load()
  } catch (e) {
    error.value = e.message || '评测执行失败'
  } finally {
    evaluating.value = false
  }
}

function statusClass(status) {
  return String(status || 'UNKNOWN').toLowerCase()
}

function statusLabel(status) {
  return { UP: '运行正常', DEGRADED: '部分降级', DOWN: '不可用', UNKNOWN: '未知' }[status] || status || '未知'
}

function percent(value) {
  const n = Number(value || 0)
  return `${n.toFixed(n % 1 ? 1 : 0)}%`
}

function count(value) {
  return Number(value || 0).toLocaleString('zh-CN')
}

onMounted(load)
</script>

<template>
  <div class="dashboard-shell">
    <aside class="dashboard-rail">
      <a class="brand" href="/ui/"><span class="brand-mark">A</span><span>Agent Studio</span></a>
      <div class="rail-label">OBSERVABILITY</div>
      <a class="rail-link active" href="/ui/dashboard.html"><span>◈</span> 中台观测</a>
      <a class="rail-link" href="/ui/"><span>✳</span> 智能体对话</a>
      <a class="rail-link" href="/ai/kb.html"><span>▤</span> 知识库</a>
      <a class="rail-link" href="/ai/stats.html"><span>▥</span> 工具统计</a>
      <div class="rail-bottom"><span class="pulse"></span><span>Java 服务在线</span><small>v1.0</small></div>
    </aside>

    <main class="dashboard-main">
      <header class="dashboard-header">
        <div>
          <p class="eyebrow">AI AGENT PLATFORM / CONTROL CENTER</p>
          <h1>三大中台观测中心</h1>
          <p class="subtitle">把数据、评测和安全治理纳入同一条可观测链路。</p>
        </div>
        <div class="header-actions">
          <label class="tenant-input">租户 <input v-model="tenant" @change="load" /></label>
          <select v-model="hours" @change="load"><option :value="24">近 24 小时</option><option :value="72">近 3 天</option><option :value="168">近 7 天</option></select>
          <button class="refresh" :disabled="evaluating || loading" @click="runEvaluation">{{ evaluating ? '评测中…' : '运行回归评测' }}</button>
          <button class="refresh" :disabled="loading || evaluating" @click="load">{{ loading ? '刷新中…' : '刷新数据' }}</button>
        </div>
      </header>

      <div v-if="error" class="alert">{{ error }} <button @click="load">重试</button></div>
      <div v-if="summary" class="content">
        <section class="overview-grid">
          <article class="overview-card overview-data"><div class="card-kicker">DATA MIDDLE PLATFORM</div><div class="card-title"><h2>数据中台</h2><span :class="['status', statusClass(data.status)]">{{ statusLabel(data.status) }}</span></div><p>知识库、RAG 索引与工具运行数据</p><strong>{{ count(data.knowledgeBase?.docCount) }}</strong><small>已导入文档</small><div class="mini-stats"><span>{{ count(data.rag?.chunkInMemory) }} <small>索引切块</small></span><span>{{ percent(data.toolMetrics?.successRate) }} <small>工具成功率</small></span></div></article>
          <article class="overview-card overview-eval"><div class="card-kicker">EVALUATION MIDDLE PLATFORM</div><div class="card-title"><h2>评测中台</h2><span :class="['status', statusClass(evaluation.status)]">{{ statusLabel(evaluation.status) }}</span></div><p>Golden Set、在线反馈与回归评测</p><strong>{{ count(evaluation.goldenCases) }}</strong><small>评测样本</small><div class="mini-stats"><span>{{ percent(lastRun.keywordRate) }} <small>关键词命中</small></span><span>{{ percent(lastRun.toolRate) }} <small>工具命中</small></span></div></article>
          <article class="overview-card overview-security"><div class="card-kicker">SECURITY & RISK CONTROL</div><div class="card-title"><h2>安全风控中台</h2><span :class="['status', statusClass(security.status)]">{{ statusLabel(security.status) }}</span></div><p>护栏、审核、权限与人工审批</p><strong>{{ count(security.pendingApprovals) }}</strong><small>待处理审批</small><div class="mini-stats"><span>{{ security.governance?.inputGuard ? '开启' : '关闭' }} <small>输入护栏</small></span><span>{{ security.governance?.outputGuard ? '开启' : '关闭' }} <small>输出护栏</small></span></div></article>
        </section>

        <section class="panel-grid">
          <article class="panel wide"><div class="panel-heading"><div><p class="panel-kicker">DATA FLOW</p><h3>数据资产与检索链路</h3></div><span class="panel-meta">{{ data.knowledgeBase?.domain || summary.domain }} 域</span></div><div class="pipeline"><div class="pipeline-step"><span>01</span><b>文档接入</b><small>{{ count(data.knowledgeBase?.docCount) }} 篇 · {{ count(data.knowledgeBase?.charCount) }} 字符</small></div><i>→</i><div class="pipeline-step"><span>02</span><b>切块索引</b><small>{{ count(data.rag?.chunkInMemory) }} 块 · {{ data.rag?.embedModel || 'local-hash' }}</small></div><i>→</i><div class="pipeline-step"><span>03</span><b>混合检索</b><small>向量 {{ data.rag?.vectorDim || '-' }} 维 · Top K {{ data.rag?.topK || 5 }}</small></div><i>→</i><div class="pipeline-step"><span>04</span><b>工具执行</b><small>{{ count(data.toolMetrics?.total) }} 次调用 · 平均 {{ data.toolMetrics?.avgCostMs || 0 }} ms</small></div></div></article>
          <article class="panel"><div class="panel-heading"><div><p class="panel-kicker">EVALUATION LOOP</p><h3>评测闭环</h3></div><span class="panel-meta">{{ lastRunDate }}</span></div><div class="metric-list"><div><span>最近一次样本</span><b>{{ count(lastRun.total) }}</b></div><div><span>关键词命中率</span><b>{{ percent(lastRun.keywordRate) }}</b></div><div><span>工具命中率</span><b>{{ percent(lastRun.toolRate) }}</b></div><div><span>平均响应耗时</span><b>{{ lastRun.avgCostMs || 0 }} ms</b></div></div><div class="feedback-line"><span>用户反馈 {{ count(evaluation.feedback?.total) }}</span><span class="good">赞 {{ count(evaluation.feedback?.good) }}</span><span class="bad">踩 {{ count(evaluation.feedback?.bad) }}</span></div></article>
          <article class="panel wide"><div class="panel-heading"><div><p class="panel-kicker">TOOL OBSERVABILITY</p><h3>工具调用健康度</h3></div><span class="panel-meta">{{ hours }}h window</span></div><div class="table-wrap"><table><thead><tr><th>工具</th><th>调用次数</th><th>成功率</th><th>平均耗时</th><th>最长耗时</th></tr></thead><tbody><tr v-for="row in toolRows.slice(0, 6)" :key="row.tool"><td><b>{{ row.tool }}</b></td><td>{{ count(row.calls) }}</td><td><span :class="['rate', row.successRate >= 95 ? 'good' : 'warn']">{{ percent(row.successRate) }}</span></td><td>{{ row.avgCostMs }} ms</td><td>{{ row.maxCostMs }} ms</td></tr><tr v-if="!toolRows.length"><td colspan="5" class="empty-cell">暂无工具调用数据</td></tr></tbody></table></div></article>
          <article class="panel"><div class="panel-heading"><div><p class="panel-kicker">RISK CONTROL</p><h3>安全策略状态</h3></div><span :class="['status', statusClass(security.status)]">{{ statusLabel(security.status) }}</span></div><div v-if="security.issues?.length" class="issue-list"><span v-for="issue in security.issues" :key="issue">{{ issue }}</span></div><div class="risk-tags"><span v-for="category in security.moderationCategories || []" :key="category">{{ category }}</span></div><div class="security-list"><div><span>输入注入拦截</span><b>{{ security.governance?.inputGuard ? 'ON' : 'OFF' }}</b></div><div><span>输出脱敏</span><b>{{ security.governance?.outputGuard ? 'ON' : 'OFF' }}</b></div><div><span>审批队列</span><b>{{ count(security.pendingApprovals) }}</b></div><div><span>演示保护</span><b>{{ security.demo?.enabled ? 'ON' : 'OFF' }}</b></div></div></article>
        </section>

        <section class="panel history-panel"><div class="panel-heading"><div><p class="panel-kicker">REGRESSION HISTORY</p><h3>最近评测趋势</h3></div><span class="panel-meta">当前租户 · {{ summary?.domain || '-' }} 域</span></div><div class="history-list"><div v-for="run in history" :key="run.finishedAt"><time>{{ new Date(run.finishedAt).toLocaleString('zh-CN') }}</time><span>{{ count(run.total) }} 个样本</span><b>关键词 {{ percent(run.keywordRate) }}</b><b>工具 {{ percent(run.toolRate) }}</b><span>{{ run.avgCostMs || 0 }} ms</span></div><p v-if="!history.length" class="empty-cell">尚无评测记录，可以运行一次回归评测。</p></div></section>
        <section class="bottom-strip"><span><i class="pulse"></i> 服务状态 {{ runtime.status }}</span><span>模型 {{ runtime.llmModel || '-' }} · {{ runtime.llmConfigured ? '已配置' : '规则引擎兜底' }}</span><span>向量模型 {{ runtime.embeddingModel }}</span><span>更新时间 {{ generatedAt }}</span><span class="failures" v-if="failures.length">近窗口失败 {{ failures.length }} 次</span></section>
      </div>
    </main>
  </div>
</template>
