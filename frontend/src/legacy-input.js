import './input-tools.css'
import { mountInputTools } from './input-tools.js'

const input = document.getElementById('input')
const send = document.getElementById('send')
const host = document.querySelector('.composer-inner')
if (input && host && send) {
  const tools = mountInputTools(host, input, {
    actionsHost: host.querySelector('.composer-tools'),
    inlineInput: false,
    isDisabled: () => send.disabled,
    onBusyChange: busy => { input.dataset.recognitionBusy = String(busy) },
    onImageSelected: file => {
      window.aiPendingImageFile = file
      if (window.aiPendingImagePreview) URL.revokeObjectURL(window.aiPendingImagePreview)
      window.aiPendingImagePreview = URL.createObjectURL(file)
      let preview = host.querySelector('.image-attachment')
      if (!preview) { preview = document.createElement('div'); preview.className = 'image-attachment'; host.querySelector('.composer-toolbar').before(preview) }
      const image = document.createElement('img')
      image.src = window.aiPendingImagePreview
      image.alt = '待发送图片'
      const caption = document.createElement('span')
      caption.textContent = '发送图片后提取关键词并检索回答'
      const remove = document.createElement('button')
      remove.type = 'button'
      remove.textContent = '×'
      remove.setAttribute('aria-label', '移除图片')
      remove.onclick = () => { URL.revokeObjectURL(window.aiPendingImagePreview); window.aiPendingImageFile = null; window.aiPendingImagePreview = null; preview.remove() }
      preview.replaceChildren(image, caption, remove)
    }
  })
  window.addEventListener('pagehide', () => tools.destroy(), { once: true })
}
