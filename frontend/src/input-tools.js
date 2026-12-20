export function mountInputTools(host, input, options = {}) {
  const apiBase = options.apiBase || ''
  const Recognition = window.SpeechRecognition || window.webkitSpeechRecognition
  let recognition
  let recorder
  let microphone
  let destroyed = false
  let busy = false
  let recording = false
  let stopping = false
  let serverSpeech = false
  let timer
  const pending = new AbortController()
  const disabled = () => busy || recording || Boolean(options.isDisabled?.())

  const controls = document.createElement('div')
  controls.className = 'input-tools'
  controls.classList.toggle('input-tools-external', options.inlineInput === false)
  controls.innerHTML = '<div class="input-tools-bar"><button type="button" class="input-tool add-tool" aria-label="添加图片" title="上传图片">' +
    '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M20.5 11.5 12 20a6 6 0 0 1-8.5-8.5L12 3a4 4 0 0 1 5.7 5.7l-8.5 8.5a2 2 0 0 1-2.9-2.9l8-8"/></svg></button>' +
    '<div class="input-tools-field"></div><div class="input-tools-buttons">' +
    '<button type="button" class="input-tool voice-tool" aria-label="语音输入" title="语音输入" aria-pressed="false">' +
    '<svg viewBox="0 0 24 24" aria-hidden="true"><rect x="9" y="3" width="6" height="12" rx="3"/><path d="M5.5 11a6.5 6.5 0 0 0 13 0M12 18v3m-4 0h8"/></svg></button>' +
    '<button type="button" class="input-tool image-tool" aria-label="截图识别" title="上传截图并识别内容">' +
    '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M8 4H5a1 1 0 0 0-1 1v3m12-4h3a1 1 0 0 1 1 1v3M8 20H5a1 1 0 0 1-1-1v-3m12 4h3a1 1 0 0 0 1-1v-3"/><circle cx="12" cy="12" r="4"/><circle cx="18.5" cy="5.5" r=".7"/></svg></button></div>' +
    '<input type="file" class="input-tool-file" accept="image/png,image/jpeg,image/webp" aria-label="选择截图" hidden></div>' +
    '<span class="input-tool-status" role="status" aria-live="polite"></span>'
  host.append(controls)
  if (options.inlineInput !== false) controls.querySelector('.input-tools-field').append(input)
  const addButton = controls.querySelector('.add-tool')
  const voiceButton = controls.querySelector('.voice-tool')
  const imageButton = controls.querySelector('.image-tool')
  const fileInput = controls.querySelector('.input-tool-file')
  const status = controls.querySelector('.input-tool-status')
  const actionButtons = [addButton, voiceButton, imageButton]
  if (options.actionsHost) options.actionsHost.append(...actionButtons)

  function notice(text, error = false) {
    if (destroyed) return
    status.textContent = text
    status.classList.toggle('error', error)
  }

  function refresh() {
    if (destroyed) return
    const voiceLabel = stopping ? '正在结束录音' : recording ? '结束录音' : '语音输入'
    voiceButton.setAttribute('aria-label', voiceLabel)
    voiceButton.title = voiceLabel
    voiceButton.setAttribute('aria-pressed', String(recording))
    voiceButton.disabled = stopping || busy || Boolean(options.isDisabled?.())
    addButton.disabled = disabled()
    imageButton.disabled = disabled()
    input.readOnly = recording || busy || Boolean(options.isDisabled?.())
    options.onBusyChange?.(recording || busy)
  }

  function appendText(text) {
    if (destroyed) return
    const start = options.replaceText ? 0 : (input.selectionStart ?? input.value.length)
    const end = options.replaceText ? input.value.length : (input.selectionEnd ?? input.value.length)
    const prefix = input.value.slice(0, start)
    const suffix = input.value.slice(end)
    const separator = prefix && !/\s$/.test(prefix) ? '\n' : ''
    const inserted = separator + text.trim() + (suffix ? '\n' : '')
    input.value = prefix + inserted + suffix
    input.setSelectionRange(start + inserted.length, start + inserted.length)
    input.dispatchEvent(new Event('input', { bubbles: true }))
    input.focus()
  }

  function releaseMicrophone() {
    clearTimeout(timer)
    microphone?.getTracks().forEach(track => track.stop())
    microphone = undefined
  }

  async function transcribe(blob) {
    busy = true
    refresh()
    notice('正在识别语音…')
    let recognizedText = ''
    try {
      const form = new FormData()
      const extension = blob.type.includes('mp4') ? 'm4a' : blob.type.includes('ogg') ? 'ogg' : 'webm'
      form.append('file', blob, 'recording.' + extension)
      const response = await fetch(apiBase + '/ai/input/transcribe', {
        method: 'POST', body: form, signal: pending.signal,
        headers: { 'X-Tenant-Id': localStorage.getItem('ai_tenant') || 'default' }
      })
      const result = await response.json()
      if (!response.ok || result.code !== 200) throw new Error(result.msg || '语音识别失败，请重试')
      if (!result.data?.text?.trim()) throw new Error('没有识别到语音，请靠近麦克风重试')
      recognizedText = result.data.text.trim()
      appendText(recognizedText)
      notice(options.onTextReady ? '语音识别完成，正在搜索…' : '语音已转为文字，可编辑后发送')
    } catch (error) {
      notice(error.message || '语音识别服务连接失败', true)
    } finally {
      busy = false
      refresh()
    }
    if (recognizedText) options.onTextReady?.(recognizedText)
  }

  async function startServerSpeech() {
    busy = true
    refresh()
    notice('正在请求麦克风权限…')
    try {
      microphone = await navigator.mediaDevices.getUserMedia({ audio: true })
      if (destroyed) { releaseMicrophone(); return }
      const mimeType = ['audio/webm;codecs=opus', 'audio/mp4', 'audio/ogg;codecs=opus']
        .find(type => MediaRecorder.isTypeSupported(type))
      recorder = new MediaRecorder(microphone, mimeType ? { mimeType } : {})
      const chunks = []
      recorder.ondataavailable = event => { if (event.data.size) chunks.push(event.data) }
      recorder.onerror = () => { notice('录音失败，请检查麦克风后重试', true); stopRecording() }
      recorder.onstop = () => {
        releaseMicrophone()
        recording = false
        stopping = false
        if (!destroyed && chunks.length) transcribe(new Blob(chunks, { type: recorder.mimeType }))
        else { refresh(); notice('没有录到声音，请重试', true) }
      }
      recorder.start()
      recording = true
      timer = setTimeout(stopRecording, 60_000)
      notice('正在录音，点击“结束录音”转文字，最长 60 秒')
    } catch (error) {
      releaseMicrophone()
      notice(error.name === 'NotAllowedError' ? '请允许浏览器使用麦克风后重试' : '无法使用麦克风，请检查设备和浏览器权限', true)
    } finally {
      busy = false
      refresh()
    }
  }

  function startBrowserSpeech() {
    if (!Recognition) {
      notice('当前浏览器需要配置服务端语音识别，或使用支持语音识别的 Chrome / Edge', true)
      return
    }
    recognition = new Recognition()
    recognition.lang = 'zh-CN'
    recognition.continuous = true
    recognition.interimResults = true
    const base = options.replaceText ? '' : input.value
    let finalText = ''
    recognition.onresult = event => {
      if (destroyed) return
      let interim = ''
      for (let index = event.resultIndex; index < event.results.length; index++) {
        if (event.results[index].isFinal) finalText += event.results[index][0].transcript
        else interim += event.results[index][0].transcript
      }
      input.value = base + (base && !/\s$/.test(base) ? '\n' : '') + finalText + interim
      input.dispatchEvent(new Event('input', { bubbles: true }))
    }
    recognition.onerror = event => {
      const errors = {
        'not-allowed': '请允许浏览器使用麦克风后重试',
        'service-not-allowed': '浏览器语音服务不可用，请配置服务端语音识别',
        'audio-capture': '没有可用的麦克风，请检查设备',
        'network': '浏览器语音服务连接失败，请检查网络或配置服务端语音识别',
        'no-speech': '没有检测到语音，请靠近麦克风重试',
        'aborted': '语音输入已结束'
      }
      notice(errors[event.error] || '语音识别失败，请重试', true)
    }
    recognition.onend = () => {
      clearTimeout(timer)
      recording = false
      stopping = false
      refresh()
      if (!status.classList.contains('error')) {
        notice(options.onTextReady ? '语音识别完成，正在搜索…' : '语音输入已结束，可编辑后发送')
        if (finalText.trim()) options.onTextReady?.(input.value.trim())
      }
    }
    try {
      recognition.start()
      recording = true
      refresh()
      timer = setTimeout(stopRecording, 60_000)
      notice('正在听，请说话，点击“结束录音”完成输入')
    } catch {
      recording = false
      refresh()
      notice('语音识别启动失败，请重试', true)
    }
  }

  function stopRecording() {
    if (!recording || stopping) return
    stopping = true
    clearTimeout(timer)
    if (recorder?.state === 'recording') recorder.stop()
    else recognition?.stop()
    refresh()
  }

  function acceptImage(file) {
    if (disabled() || destroyed) return
    if (!['image/png', 'image/jpeg', 'image/webp'].includes(file.type)) { notice('请选择 PNG、JPG 或 WebP 图片', true); return }
    if (!file.size || file.size > 10 * 1024 * 1024) { notice('图片大小须在 10 MB 以内', true); return }
    options.onImageSelected?.(file)
    notice(options.imageSelectedNotice || '图片已添加，发送后将由视觉模型识别并回答')
  }

  const onVoice = () => {
    if (recording) { stopRecording(); return }
    if (disabled()) return
    if (!window.isSecureContext) { notice('语音输入需要通过 localhost 或 HTTPS 打开页面', true); return }
    if (serverSpeech && navigator.mediaDevices?.getUserMedia && window.MediaRecorder) startServerSpeech()
    else startBrowserSpeech()
  }
  const onPick = () => { fileInput.value = ''; fileInput.click() }
  const onFile = () => { if (fileInput.files[0]) acceptImage(fileInput.files[0]) }
  const onPaste = event => {
    const item = [...(event.clipboardData?.items || [])].find(item => item.type.startsWith('image/'))
    if (!item) return
    event.preventDefault()
    const file = item.getAsFile()
    if (file) acceptImage(file)
  }
  const onDrag = event => { if ([...(event.dataTransfer?.types || [])].includes('Files')) event.preventDefault() }
  const onDrop = event => {
    if (!event.dataTransfer?.files.length) return
    event.preventDefault()
    acceptImage(event.dataTransfer.files[0])
  }
  addButton.addEventListener('click', onPick)
  voiceButton.addEventListener('click', onVoice)
  imageButton.addEventListener('click', onPick)
  fileInput.addEventListener('change', onFile)
  input.addEventListener('paste', onPaste)
  input.addEventListener('dragover', onDrag)
  input.addEventListener('drop', onDrop)
  fetch(apiBase + '/ai/input/capabilities', { signal: pending.signal })
    .then(response => response.ok ? response.json() : null)
    .then(result => { serverSpeech = Boolean(result?.data?.serverSpeech) })
    .catch(() => {})
  refresh()
  return {
    refresh,
    clearNotice() { notice('') },
    destroy() {
      destroyed = true
      pending.abort()
      clearTimeout(timer)
      recognition?.abort()
      if (recorder?.state === 'recording') recorder.stop()
      releaseMicrophone()
      input.readOnly = false
      input.removeEventListener('paste', onPaste)
      input.removeEventListener('dragover', onDrag)
      input.removeEventListener('drop', onDrop)
      addButton.removeEventListener('click', onPick)
      voiceButton.removeEventListener('click', onVoice)
      imageButton.removeEventListener('click', onPick)
      fileInput.removeEventListener('change', onFile)
      if (options.actionsHost) actionButtons.forEach(button => button.remove())
      controls.remove()
    }
  }
}
