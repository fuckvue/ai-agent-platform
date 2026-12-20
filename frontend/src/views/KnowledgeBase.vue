<script setup>
import { computed, onActivated, ref } from 'vue'
import { requestJson } from '../api.js'

const props = defineProps({ tenant: { type: String, required: true } })
const emit = defineEmits(['busy'])
const documents = ref([])
const stats = ref({})
const loading = ref(false)
const uploading = ref(false)
const deleting = ref(null)
const error = ref('')
const message = ref('')
const messageError = ref(false)
const dragOver = ref(false)
const fileInput = ref(null)
const busy = computed(() => uploading.value || deleting.value !== null)
let loadVersion = 0

async function load() {
  const version = ++loadVersion
  loading.value = true
  error.value = ''
  const results = await Promise.allSettled([
    requestJson('/ai/kb/stats', {}, props.tenant),
    requestJson('/ai/kb/list', {}, props.tenant)
  ])
  if (version !== loadVersion) return
  if (results[0].status === 'fulfilled') stats.value = results[0].value || {}
  if (results[1].status === 'fulfilled') documents.value = results[1].value || []
  error.value = results.filter(result => result.status === 'rejected').map(result => result.reason.message).join('；')
  loading.value = false
}

async function upload(file) {
  if (!file || busy.value) return
  messageError.value = false
  if (!/\.(pdf|docx|txt|md)$/i.test(file.name) || !file.size || file.size > 30 * 1024 * 1024) {
    message.value = '请选择非空的 PDF、DOCX、TXT 或 MD 文件，大小不能超过 30 MB。'
    messageError.value = true
    return
  }
  uploading.value = true
  emit('busy', { view: 'knowledge', busy: true })
  message.value = `正在上传并解析《${file.name}》…`
  try {
    const form = new FormData()
    form.append('file', file)
    const result = await requestJson('/ai/kb/upload', { method: 'POST', body: form }, props.tenant)
    message.value = `已导入《${result.name}》，共 ${result.charCount} 字，${result.indexed ? `已索引 ${result.chunkCount} 个切块` : '当前领域尚未建立索引'}。`
    await load()
  } catch (cause) {
    message.value = `上传失败，${cause.message}`
    messageError.value = true
  } finally {
    uploading.value = false
    emit('busy', { view: 'knowledge', busy: false })
  }
}

function selectFile(event) {
  upload(event.target.files[0])
  event.target.value = ''
}

function dropFile(event) {
  dragOver.value = false
  upload(event.dataTransfer.files[0])
}

async function deleteDocument(document) {
  if (busy.value || !window.confirm(`确定删除文档《${document.name}》？`)) return
  deleting.value = document.id
  emit('busy', { view: 'knowledge', busy: true })
  messageError.value = false
  try {
    const deleted = await requestJson(`/ai/kb/delete/${encodeURIComponent(document.id)}`, { method: 'DELETE' }, props.tenant)
    if (deleted !== true) throw new Error('文档已不存在或无权删除')
    message.value = `已删除《${document.name}》。`
    await load()
  } catch (cause) {
    message.value = `删除失败，${cause.message}`
    messageError.value = true
  } finally {
    deleting.value = null
    emit('busy', { view: 'knowledge', busy: false })
  }
}

onActivated(() => { if (!busy.value) load() })
</script>

<template>
  <div class="admin-page">
    <header class="page-heading">
      <div><h1>文档知识库</h1><p>上传文档并建立检索索引，在智能体对话中引用知识库内容。</p></div>
      <button class="ui-button" :disabled="loading || busy" @click="load">{{ loading ? '刷新中…' : '刷新列表' }}</button>
    </header>
    <div v-if="error" class="ui-alert error" role="alert">{{ error }} <button class="text-button" :disabled="loading" @click="load">重试</button></div>
    <section class="stat-grid" aria-label="知识库概况">
      <article class="stat-card"><span>已导入文档</span><strong>{{ (stats.docCount || 0).toLocaleString('zh-CN') }}<small>篇</small></strong></article>
      <article class="stat-card"><span>文档字符总量</span><strong>{{ (stats.charCount || 0).toLocaleString('zh-CN') }}</strong></article>
      <article class="stat-card"><span>当前领域</span><strong class="text-value">{{ stats.domain || '—' }}</strong></article>
    </section>
    <section class="ui-panel">
      <h2>上传文档</h2>
      <input ref="fileInput" class="visually-hidden" type="file" accept=".pdf,.docx,.txt,.md" aria-label="选择知识库文档" :disabled="busy" @change="selectFile">
      <button class="upload-zone" :class="{ over: dragOver }" :disabled="busy" @click="fileInput.click()"
        @dragover.prevent="dragOver = true" @dragleave.prevent="dragOver = false" @drop.prevent="dropFile">
        <span class="upload-symbol" aria-hidden="true">⇧</span>
        <strong>{{ uploading ? '正在上传并解析文档…' : '将文件拖到此处，或点击上传' }}</strong>
        <span>支持 PDF、DOCX、TXT、MD，单个文件不超过 30 MB</span>
      </button>
      <div v-if="uploading" class="upload-progress" role="status" aria-label="正在解析文档"><i></i></div>
      <p v-if="message" class="operation-message" :class="{ error: messageError }" role="status">{{ message }}</p>
    </section>
    <section class="ui-panel">
      <div class="section-heading"><h2>文档列表</h2><span>{{ documents.length }} 篇文档</span></div>
      <div class="table-wrap">
        <table class="ui-table">
          <thead><tr><th>ID</th><th>文件名</th><th>类型</th><th>字数</th><th>切块</th><th>上传时间</th><th>操作</th></tr></thead>
          <tbody>
            <tr v-for="document in documents" :key="document.id">
              <td>{{ document.id }}</td><td><strong>{{ document.name }}</strong></td><td><span class="type-tag">{{ document.fileType }}</span></td>
              <td>{{ document.charCount }}</td><td>{{ document.chunkCount }}</td><td class="nowrap">{{ String(document.createdAt || '').replace('T', ' ').slice(0, 19) }}</td>
              <td><button class="text-button danger" :disabled="busy" :aria-label="'删除 ' + document.name" @click="deleteDocument(document)">{{ deleting === document.id ? '删除中…' : '删除' }}</button></td>
            </tr>
            <tr v-if="!documents.length"><td colspan="7" class="empty-cell">{{ loading ? '正在加载文档…' : error ? '文档列表暂不可用，请重试' : '暂无文档，请先上传文件' }}</td></tr>
          </tbody>
        </table>
      </div>
    </section>
  </div>
</template>
