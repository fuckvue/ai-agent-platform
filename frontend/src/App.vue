<script setup>
import { computed, nextTick, onMounted, onBeforeUnmount, ref, watch } from 'vue'
import { mountInputTools } from './input-tools.js'
import './input-tools.css'
import Dashboard from './dashboard/Dashboard.vue'
import KnowledgeBase from './views/KnowledgeBase.vue'
import ToolStats from './views/ToolStats.vue'
import { requestJson } from './api.js'

const views = [
  { id: 'chat', label: '智能体对话', icon: '◈' },
  { id: 'dashboard', label: '中台观测', icon: '▦' },
  { id: 'knowledge', label: '知识库', icon: '▤' },
  { id: 'stats', label: '工具统计', icon: '▥' }
]
const viewComponents = { dashboard: Dashboard, knowledge: KnowledgeBase, stats: ToolStats }
const activeView = ref('chat')
const dashboardAccess = ref(false)
const permissionMessage = ref('')
const currentView = computed(() => views.find(view => view.id === activeView.value))
const tenant = ref(localStorage.getItem('ai_tenant') || 'default')
const tenants = ref([{ tenantId: tenant.value, name: tenant.value }])
const busyViews = ref({})
const managementBusy = computed(() => Object.values(busyViews.value).some(Boolean))
function setManagementBusy({ view, busy }) {
  busyViews.value[view] = busy
}

function syncView() {
  const id = location.hash.slice(1) || (location.pathname.endsWith('/dashboard.html') ? 'dashboard' : 'chat')
  if (id === 'dashboard' && !dashboardAccess.value) {
    activeView.value = 'chat'
    permissionMessage.value = '中台观测仅对管理员和运营人员开放。'
  } else {
    activeView.value = views.some(view => view.id === id) ? id : 'chat'
    if (activeView.value === 'dashboard') permissionMessage.value = ''
  }
  document.title = currentView.value.label + ' · Agent Studio'
}

function newChat() {
  if (sending.value || recognitionBusy.value) return
  for (const message of messages.value) if (message.imagePreview) URL.revokeObjectURL(message.imagePreview)
  messages.value = []
  location.hash = 'chat'
}

function changeTenant() {
  localStorage.setItem('ai_tenant', tenant.value)
  newChat()
  removeSelectedImage()
  prompt.value = ''
}

syncView()

const sessionId = localStorage.getItem('ai-session-id') || crypto.randomUUID()
localStorage.setItem('ai-session-id', sessionId)
const messages = ref([])
const prompt = ref('')
const selectedImage = ref(null)
const sending = ref(false)
const webSearch = ref(false)
const conversation = ref(null)
const recognitionBusy = ref(false)
const inputElement = ref(null)
const inputToolsHost = ref(null)
const composerToolsHost = ref(null)
let inputTools
const canSend = computed(() => (prompt.value.trim().length > 0 || Boolean(selectedImage.value)) && !sending.value && !recognitionBusy.value)
onMounted(async () => {
  window.addEventListener('hashchange', syncView)
  inputTools = mountInputTools(inputToolsHost.value, inputElement.value, {
    actionsHost: composerToolsHost.value,
    inlineInput: false,
    isDisabled: () => sending.value,
    onBusyChange: busy => { recognitionBusy.value = busy },
    onImageSelected: file => { removeSelectedImage(); selectedImage.value = { file, preview: URL.createObjectURL(file) } }
  })
  try {
    const profile = await requestJson('/ai/auth/me')
    dashboardAccess.value = profile.role === 'admin' || profile.role === 'operator'
  } catch { dashboardAccess.value = false }
  syncView()
  try {
    const result = await requestJson('/ai/tenants')
    const available = result.tenants
    if (Array.isArray(available) && available.length) {
      tenants.value = available
      if (!available.some(item => item.tenantId === tenant.value)) {
        tenant.value = available[0].tenantId
        changeTenant()
      }
    }
  } catch { /* 保留当前租户，具体页面显示接口错误。 */ }
})
watch(sending, () => inputTools?.refresh())
onBeforeUnmount(() => {
  window.removeEventListener('hashchange', syncView)
  inputTools?.destroy()
  for (const message of messages.value) if (message.imagePreview) URL.revokeObjectURL(message.imagePreview)
  if (selectedImage.value) URL.revokeObjectURL(selectedImage.value.preview)
})

function onPromptEnter(event) {
  if (event.shiftKey || event.isComposing || event.keyCode === 229) return
  event.preventDefault()
  sendMessage()
}

function removeSelectedImage() {
  if (selectedImage.value) URL.revokeObjectURL(selectedImage.value.preview)
  selectedImage.value = null
  inputTools?.clearNotice()
}

async function sendMessage(text = prompt.value) {
  const question = text.trim()
  const image = selectedImage.value
  if ((!question && !image) || sending.value || recognitionBusy.value) return
  sending.value = true
  let imageDataUrl
  try { imageDataUrl = image ? await new Promise((resolve, reject) => {
    const reader = new FileReader()
    reader.onload = () => resolve(reader.result)
    reader.onerror = () => reject(new Error('读取图片失败，请重试'))
    reader.readAsDataURL(image.file)
  }) : null } catch (error) { sending.value = false; window.alert(error.message); return }
  prompt.value = ''
  selectedImage.value = null
  if (image) inputTools?.clearNotice()
  messages.value.push({ role: 'user', content: question || '请识别并回答这张图片', imagePreview: image?.preview, tools: [] })
  messages.value.push({ role: 'assistant', content: '', tools: [] })
  const answer = messages.value[messages.value.length - 1]
  sending.value = true
  await nextTick()
  conversation.value?.scrollTo({ top: conversation.value.scrollHeight, behavior: 'smooth' })

  try {
    const response = await fetch('/ai/chat/stream', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', 'X-Tenant-Id': localStorage.getItem('ai_tenant') || 'default' },
      body: JSON.stringify({ sessionId, message: question, webSearch: webSearch.value, imageDataUrl })
    })
    if (!response.ok || !response.body) throw new Error(`请求失败（${response.status}）`)
    const reader = response.body.getReader()
    const decoder = new TextDecoder()
    let buffer = ''
    while (true) {
      const { value, done } = await reader.read()
      if (done) break
      buffer += decoder.decode(value, { stream: true }).replace(/\r/g, '')
      const events = buffer.split('\n\n')
      buffer = events.pop() || ''
      for (const eventText of events) {
        const eventName = eventText.match(/^event:\s*(.+)$/m)?.[1]
        const data = eventText.match(/^data:\s*(.+)$/m)?.[1]
        if (!data) continue
        const payload = JSON.parse(data)
        if (eventName === 'status') answer.status = payload.message
        if (eventName === 'delta') { answer.status = ''; answer.content += payload.text || payload.delta || '' }
        if (eventName === 'reset') answer.content = ''
        if (eventName === 'done') answer.content = payload.answer || answer.content
        if (eventName === 'tool') answer.tools.push(payload.name || payload.toolName || '工具调用')
        if (eventName === 'error') throw new Error(payload.message || '生成失败')
        await nextTick()
        conversation.value?.scrollTo({ top: conversation.value.scrollHeight, behavior: 'smooth' })
      }
    }
    if (!answer.content) answer.content = '本次请求已结束。'
  } catch (error) {
    answer.content = error.message || '连接服务失败，请检查 Java 主服务。'
  } finally {
    sending.value = false
  }
}
</script>

<template>
  <main class="shell">
    <aside class="rail">
      <a class="brand" href="#chat" aria-label="AI Agent 首页"><span class="brand-mark">A</span><span>Agent Studio</span></a>
      <button class="new-chat" :disabled="sending || recognitionBusy" @click="newChat"><span>＋</span> 新建对话</button>
      <div class="rail-label">工作空间</div>
      <nav aria-label="工作空间导航">
        <a v-for="view in views.filter(item => item.id !== 'dashboard' || dashboardAccess)" :key="view.id" class="nav-item" :class="{ active: activeView === view.id }"
          :href="'#' + view.id" :aria-current="activeView === view.id ? 'page' : undefined" :title="view.label">
          <span class="nav-icon" aria-hidden="true">{{ view.icon }}</span><span class="nav-label">{{ view.label }}</span>
        </a>
      </nav>
      <div class="rail-bottom"><span>Spring AI · LangGraph</span><span class="version">v1.0</span></div>
    </aside>

    <section class="workspace">
      <header class="topbar">
        <div class="breadcrumb"><span class="crumb">工作空间</span><span class="slash">/</span><strong>{{ currentView.label }}</strong></div>
        <label class="tenant-switch">租户
          <select v-model="tenant" aria-label="当前租户" :disabled="tenants.length < 2 || sending || recognitionBusy || managementBusy" @change="changeTenant">
            <option v-for="item in tenants" :key="item.tenantId" :value="item.tenantId">{{ item.name || item.tenantId }}</option>
          </select>
        </label>
      </header>
      <div v-show="activeView === 'chat'" class="chat-view">
      <div v-if="permissionMessage" class="ui-alert access-notice" role="status">{{ permissionMessage }}</div>
      <section ref="conversation" class="conversation" :class="{ empty: messages.length === 0 }">
        <div v-if="messages.length === 0" class="welcome">
          <div class="welcome-icon">✳</div>
          <div class="eyebrow">AI AGENT PLATFORM</div>
          <h1>你好，今天想解决什么问题？</h1>
          <p>从业务知识到复杂任务，直接描述你的目标。</p>
          <div class="suggestions">
            <button @click="sendMessage('E1041 故障码是什么，应该如何处理？')"><span>⌁</span><strong>排查故障码</strong><small>查询定义与建议处理步骤</small><b>↗</b></button>
            <button @click="sendMessage('帮我查看 OTA 升级任务的整体情况')"><span>◷</span><strong>查看任务进度</strong><small>汇总升级状态与失败任务</small><b>↗</b></button>
            <button @click="sendMessage('知识库里有哪些 OTA 升级手册？')"><span>▤</span><strong>搜索知识库</strong><small>查找手册、文档和历史工单</small><b>↗</b></button>
          </div>
        </div>
        <div v-else class="message-list">
          <article v-for="(message, index) in messages" :key="index" class="message" :class="message.role">
            <div class="avatar">{{ message.role === 'user' ? '你' : '✳' }}</div>
            <div class="message-body"><div class="message-heading">{{ message.role === 'user' ? '你' : 'OTA 运维助手' }}</div><img v-if="message.imagePreview" class="message-image" :src="message.imagePreview" alt="发送的截图"><p>{{ message.content || message.status }}<span v-if="sending && index === messages.length - 1" class="cursor"></span></p><div v-if="message.tools.length" class="tool-trace">已调用 {{ [...new Set(message.tools)].join('、') }}</div></div>
          </article>
        </div>
      </section>
      <footer class="composer-wrap">
        <form class="composer" @submit.prevent="sendMessage()">
          <div class="composer-input-host">
            <textarea ref="inputElement" v-model="prompt" rows="3" aria-label="消息" placeholder="给 Agent 发送消息"
              :readonly="sending || recognitionBusy"
              @keydown.enter="onPromptEnter"></textarea>
            <div ref="inputToolsHost"></div>
          </div>
          <div v-if="selectedImage" class="image-attachment">
            <img :src="selectedImage.preview" alt="待发送图片">
            <span>图片将发送给视觉模型</span>
            <button type="button" aria-label="移除图片" @click="removeSelectedImage">×</button>
          </div>
          <div class="composer-toolbar">
            <label class="web-toggle" :class="{ enabled: webSearch }">
              <input v-model="webSearch" type="checkbox" aria-label="联网搜索">
              <svg viewBox="0 0 24 24" aria-hidden="true"><circle cx="12" cy="12" r="9"/><path d="M3 12h18M12 3a15 15 0 0 1 0 18M12 3a15 15 0 0 0 0 18"/></svg>
              <span>联网搜索</span>
            </label>
            <div ref="composerToolsHost" class="composer-tools"></div>
            <button class="send" type="submit" :disabled="!canSend" aria-label="发送消息" title="发送消息">
              <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M12 19V5m-7 7 7-7 7 7"/></svg>
            </button>
          </div>
        </form>
        <div class="footnote">内容由 AI 生成，请核对重要信息</div>
      </footer>
      </div>
      <section v-show="activeView !== 'chat'" class="management-view" aria-label="管理工作区">
        <KeepAlive :key="tenant">
          <component :is="viewComponents[activeView]" v-if="activeView !== 'chat'" :tenant="tenant" @busy="setManagementBusy" />
        </KeepAlive>
      </section>
    </section>
  </main>
</template>
