import JSONbig from 'json-bigint'

const json = JSONbig({ storeAsString: true })

// Network chunks may split a UTF-8 character or contain multiple NDJSON records.
export async function streamAiChat(base, request, token, signal, onText) {
  const response = await fetch(base.replace(/\/$/, '') + '/ai/chat/stream', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', ...(token ? { authorization: token } : {}) },
    body: JSON.stringify(request),
    signal
  })
  if (response.status === 401) throw Object.assign(new Error('登录已过期'), { status: 401 })
  if (!response.ok || !response.body) throw new Error('AI 服务暂不可用，请稍后重试')
  const reader = response.body.getReader()
  const decoder = new TextDecoder()
  let pending = ''
  let result
  try {
    while (true) {
      const { done, value } = await reader.read()
      pending += decoder.decode(value, { stream: !done })
      const lines = pending.split('\n')
      pending = done ? '' : lines.pop()
      for (const line of lines) {
        if (!line.trim()) continue
        if (result) throw new Error('AI 回答结束后收到额外数据')
        const event = json.parse(line)
        if (event.type === 'delta') onText(event.text)
        else if (event.type === 'reset') onText('')
        else if (event.type === 'error') throw new Error(event.message)
        else if (event.type === 'done' && event.data?.reply) result = event.data
        else throw new Error('AI 响应格式异常')
      }
      if (done) {
        if (!result) throw new Error('回答传输中断，请重试')
        return result
      }
    }
  } catch (error) {
    await reader.cancel().catch(() => {})
    throw error
  } finally {
    reader.releaseLock()
  }
}
