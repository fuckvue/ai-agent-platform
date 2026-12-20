<script setup>
import { computed, nextTick, onMounted, onBeforeUnmount, ref, watch } from 'vue'
import { mountInputTools } from './input-tools.js'
import './input-tools.css'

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
let inputTools
const canSend = computed(() => (prompt.value.trim().length > 0 || Boolean(selectedImage.value)) && !sending.value && !recognitionBusy.value)
onMounted(() => {
  inputTools = mountInputTools(inputToolsHost.value, inputElement.value, {
    isDisabled: () => sending.value,
    onBusyChange: busy => { recognitionBusy.value = busy },
    onImageSelected: file => { removeSelectedImage(); selectedImage.value = { file, preview: URL.createObjectURL(file) } }
  })
})
watch(sending, () => inputTools?.refresh())
onBeforeUnmount(() => {
  inputTools?.destroy()
  for (const message of messages.value) if (message.imagePreview) URL.revokeObjectURL(message.imagePreview)
  if (selectedImage.value) URL.revokeObjectURL(selectedImage.value.preview)
})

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
      <a class="brand" href="/ui/" aria-label="AI Agent 首页"><span class="brand-mark">A</span><span>Agent Studio</span></a>
      <button class="new-chat" @click="messages = []"><span>＋</span> 新建对话</button>
      <div class="rail-label">工作空间</div>
      <button class="nav-item active"><span class="nav-icon">◈</span> 智能体对话</button>
      <a class="nav-item" href="/ui/dashboard.html"><span class="nav-icon">▦</span> 中台观测</a>
      <a class="nav-item" href="/ai/kb.html"><span class="nav-icon">▤</span> 知识库</a>
      <a class="nav-item" href="/ai/stats.html"><span class="nav-icon">▥</span> 工具统计</a>
      <div class="rail-bottom"><span class="status-dot"></span><span>Java 服务就绪</span><span class="version">v1.0</span></div>
    </aside>

    <section class="workspace">
      <header class="topbar"><div><span class="crumb">工作空间</span><span class="slash">/</span><strong>智能体对话</strong></div><div class="engine"><span class="status-dot"></span> OTA 运维助手 <span class="chevron">⌄</span></div></header>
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
        <form class="composer" @submit.prevent="sendMessage()"><div ref="inputToolsHost"></div><div v-if="selectedImage" class="image-attachment"><img :src="selectedImage.preview" alt="待发送图片"><span>图片将发送给视觉模型</span><button type="button" aria-label="移除图片" @click="removeSelectedImage">×</button></div><textarea ref="inputElement" v-model="prompt" :disabled="sending" rows="1" placeholder="描述你的问题，或输入 / 查看命令" @keydown.enter.exact="event => { if (!event.isComposing) { event.preventDefault(); sendMessage() } }"></textarea><div class="composer-actions"><div class="composer-hints"><span class="sparkle">✳</span><span>AI 生成内容请核对重要信息</span><label class="web-toggle"><input v-model="webSearch" type="checkbox"><span>联网搜索</span></label></div><button class="send" type="submit" :disabled="!canSend" aria-label="发送消息">↑</button></div></form>
        <div class="footnote">Powered by Spring AI <span>·</span> LangGraph orchestration</div>
      </footer>
    </section>
  </main>
</template>
