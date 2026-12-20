<script setup>
import { onActivated, ref } from 'vue'
import { requestJson } from '../api.js'

const props = defineProps({ tenant: { type: String, required: true } })
const summary = ref(null)
const hours = ref(24)
const loading = ref(false)
const error = ref('')
let loadVersion = 0

async function load() {
  const version = ++loadVersion
  loading.value = true
  error.value = ''
  try {
    const result = await requestJson(`/ai/tool-stats?hours=${hours.value}`, {}, props.tenant)
    if (!result || result.error) throw new Error('工具统计服务暂不可用')
    if (version === loadVersion) summary.value = result
  } catch (cause) {
    if (version === loadVersion) error.value = cause.message
  } finally {
    if (version === loadVersion) loading.value = false
  }
}

function rate(value) {
  return Math.max(0, Math.min(100, Number(value) || 0))
}

onActivated(load)
</script>

<template>
  <div class="admin-page">
    <header class="page-heading">
      <div><h1>工具调用统计</h1><p>查看工具调用成功率、响应耗时和最近失败记录。</p></div>
      <div class="page-actions">
        <select v-model="hours" aria-label="统计时间范围" :disabled="loading" @change="load"><option :value="24">近 24 小时</option><option :value="72">近 3 天</option><option :value="168">近 7 天</option></select>
        <button class="ui-button" :disabled="loading" @click="load">{{ loading ? '刷新中…' : '刷新数据' }}</button>
      </div>
    </header>
    <div v-if="error" class="ui-alert error" role="alert">{{ error }} <button class="text-button" :disabled="loading" @click="load">重试</button></div>
    <section class="stat-grid four" aria-label="工具调用概况">
      <article class="stat-card"><span>总调用次数</span><strong>{{ summary?.total ?? '—' }}</strong></article>
      <article class="stat-card"><span>成功率</span><strong>{{ summary ? rate(summary.successRate) + '%' : '—' }}</strong></article>
      <article class="stat-card"><span>平均耗时</span><strong>{{ summary?.avgCostMs ?? '—' }}<small>ms</small></strong></article>
      <article class="stat-card"><span>失败次数</span><strong :class="{ danger: summary && summary.total > summary.ok }">{{ summary ? (summary.total || 0) - (summary.ok || 0) : '—' }}</strong></article>
    </section>
    <section class="ui-panel">
      <div class="section-heading"><h2>工具调用明细</h2><span>近 {{ hours }} 小时</span></div>
      <div class="table-wrap"><table class="ui-table">
        <thead><tr><th>工具</th><th>调用次数</th><th>失败次数</th><th>成功率</th><th>平均耗时</th><th>最长耗时</th></tr></thead>
        <tbody>
          <tr v-for="tool in summary?.byTool || []" :key="tool.tool">
            <td><strong>{{ tool.tool }}</strong></td><td>{{ tool.calls }}</td><td :class="{ danger: tool.failed }">{{ tool.failed }}</td>
            <td><div class="rate-cell"><span class="rate-bar"><i :style="{ width: rate(tool.successRate) + '%' }"></i></span><span>{{ rate(tool.successRate) }}%</span></div></td>
            <td>{{ tool.avgCostMs }} ms</td><td>{{ tool.maxCostMs }} ms</td>
          </tr>
          <tr v-if="!summary?.byTool?.length"><td colspan="6" class="empty-cell">{{ loading ? '正在加载统计…' : error ? '统计数据暂不可用，请重试' : '所选时间内暂无工具调用' }}</td></tr>
        </tbody>
      </table></div>
    </section>
    <section class="ui-panel">
      <h2>最近失败记录</h2>
      <div class="table-wrap"><table class="ui-table">
        <thead><tr><th>工具</th><th>错误信息</th><th>发生时间</th></tr></thead>
        <tbody>
          <tr v-for="(failure, index) in summary?.recentFailures || []" :key="index"><td><strong>{{ failure.tool }}</strong></td><td class="danger failure-detail">{{ failure.error }}</td><td class="nowrap">{{ String(failure.createdAt || '').replace('T', ' ') }}</td></tr>
          <tr v-if="!summary?.recentFailures?.length"><td colspan="3" class="empty-cell">{{ loading ? '正在加载记录…' : error ? '失败记录暂不可用，请重试' : '所选时间内暂无失败记录' }}</td></tr>
        </tbody>
      </table></div>
    </section>
  </div>
</template>
