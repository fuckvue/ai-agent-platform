(function () {
    const apiBase = (document.querySelector('meta[name="ai-agent-base"]')?.content || location.protocol + '//' + location.hostname + ':8080').replace(/\/$/, '');
    const stylesheet = document.createElement('link');
    stylesheet.rel = 'stylesheet';
    stylesheet.href = apiBase + '/ui/input-tools.css';
    document.head.append(stylesheet);
    let modulePromise;

    async function mount(input) {
        if (input.dataset.aiSearchMounted) return;
        input.dataset.aiSearchMounted = 'true';
        const bar = input.closest('.searchbar');
        if (!bar) return;
        bar.classList.add('multimodal-search');
        input.setAttribute('aria-label', '搜索目的地、攻略、游记或用户');
        input.placeholder = '搜索旅行灵感，或用语音和图片探索';
        const addButton = document.createElement('button');
        addButton.type = 'button';
        addButton.className = 'search-add-image';
        addButton.textContent = '+';
        addButton.title = '添加图片';
        addButton.setAttribute('aria-label', '添加图片进行搜索');
        addButton.disabled = true;
        bar.prepend(addButton);
        const host = document.createElement('div');
        host.className = 'search-recognition';
        bar.append(host);
        const preview = document.createElement('div');
        preview.className = 'search-image-preview';
        preview.hidden = true;
        bar.after(preview);
        let busy = false;
        let pending;
        let previewUrl;
        let tools;
        function search() {
            const keyword = input.value.trim();
            if (!keyword || busy || input.dataset.recognitionBusy === 'true') return;
            const type = input.id === 'keyword' ? (document.querySelector('.tab-selected')?.dataset.index || '-1') : (new URLSearchParams(location.search).get('type') || '-1');
            searchByType(type, keyword);
        }
        input.addEventListener('keydown', event => {
            if (event.key === 'Enter' && !event.isComposing) {
                event.preventDefault();
                search();
            }
        });
        try {
            modulePromise ||= import(apiBase + '/ui/search-tools.js');
            const { mountInputTools } = await modulePromise;
            tools = mountInputTools(host, input, {
                apiBase,
                inlineInput: false,
                imageLabel: '图片搜索',
                imageSelectedNotice: '图片已添加，正在识别搜索关键词…',
                replaceText: true,
                isDisabled: () => busy,
                onBusyChange: active => {
                    input.dataset.recognitionBusy = String(active || busy);
                    input.readOnly = active || busy;
                    addButton.disabled = active || busy;
                },
                onTextReady: search,
                onImageSelected: async file => {
                    busy = true;
                    tools.refresh();
                    pending = new AbortController();
                    if (previewUrl) URL.revokeObjectURL(previewUrl);
                    previewUrl = URL.createObjectURL(file);
                    const image = document.createElement('img');
                    image.src = previewUrl;
                    image.alt = '正在搜索的图片';
                    const caption = document.createElement('span');
                    caption.textContent = '正在提取图片关键词…';
                    const cancel = document.createElement('button');
                    cancel.type = 'button';
                    cancel.textContent = '取消';
                    cancel.onclick = () => pending.abort();
                    preview.replaceChildren(image, caption, cancel);
                    preview.hidden = false;
                    const timeout = setTimeout(() => pending.abort(), 95000);
                    try {
                        const imageDataUrl = await new Promise((resolve, reject) => {
                            const reader = new FileReader();
                            reader.onload = () => resolve(reader.result);
                            reader.onerror = () => reject(new Error('图片读取失败，请重新选择'));
                            reader.readAsDataURL(file);
                        });
                        if (pending.signal.aborted) throw new DOMException('Aborted', 'AbortError');
                        const response = await fetch(apiBase + '/ai/input/image', {
                            method: 'POST', signal: pending.signal,
                            headers: { 'Content-Type': 'application/json', 'X-Tenant-Id': localStorage.getItem('ai_tenant') || 'default' },
                            body: JSON.stringify({ imageDataUrl, message: '提取图片中的旅游目的地、景点或其他适合本站搜索的核心关键词。' })
                        });
                        const result = await response.json();
                        if (!response.ok || result.code !== 200) throw new Error(result.msg || '图片识别失败，请重试');
                        if (!result.data?.query?.trim()) throw new Error('未识别到可靠的搜索关键词，请换一张图片或输入关键词');
                        input.value = result.data.query;
                        input.dispatchEvent(new Event('input', { bubbles: true }));
                        busy = false;
                        tools.refresh();
                        search();
                    } catch (error) {
                        caption.textContent = error.name === 'AbortError' ? '图片搜索已取消或超时，请重试' : error.message;
                        cancel.textContent = '移除';
                        cancel.onclick = () => { preview.hidden = true; URL.revokeObjectURL(previewUrl); };
                    } finally {
                        clearTimeout(timeout);
                        busy = false;
                        tools.refresh();
                    }
                }
            });
            const voiceButton = host.querySelector('.voice-tool');
            voiceButton.title = '语音搜索';
            voiceButton.setAttribute('aria-label', '语音搜索，点击开始或结束录音');
            const imageButton = host.querySelector('.image-tool');
            imageButton.title = '图片搜索，支持上传、粘贴和拖入截图';
            imageButton.setAttribute('aria-label', '图片识别搜索');
            addButton.disabled = false;
            addButton.onclick = () => {
                const fileInput = host.querySelector('.input-tool-file');
                fileInput.value = '';
                fileInput.click();
            };
            bar.after(host.querySelector('.input-tool-status'));
            window.addEventListener('pagehide', () => {
                pending?.abort();
                tools.destroy();
                if (previewUrl) URL.revokeObjectURL(previewUrl);
            }, { once: true });
        } catch (error) {
            const status = document.createElement('span');
            status.className = 'input-tool-status error';
            status.setAttribute('role', 'status');
            status.textContent = '语音和图片搜索服务暂时无法连接';
            bar.after(status);
        }
    }
    function discover() { document.querySelectorAll('#keyword, #_j_search_input').forEach(mount); }
    const observer = new MutationObserver(discover);
    observer.observe(document.documentElement, { childList: true, subtree: true });
    if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', discover);
    else discover();
})();
