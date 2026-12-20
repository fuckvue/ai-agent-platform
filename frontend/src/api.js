export async function requestJson(url, options = {}, tenant = localStorage.getItem('ai_tenant') || 'default') {
  const headers = new Headers(options.headers)
  headers.set('X-Tenant-Id', tenant)
  const response = await fetch(url, { ...options, headers })
  const body = await response.json().catch(() => null)
  if (!response.ok || body?.code !== 200) {
    throw new Error(body?.msg || `请求失败（HTTP ${response.status}）`)
  }
  return body.data
}
