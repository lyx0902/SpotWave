import test from 'node:test'
import assert from 'node:assert/strict'
import { createServer } from 'node:http'
import { streamAiChat } from '../src/api/aiStream.js'

async function mockChat(t, handler, onText = () => {}) {
  const server = createServer(handler)
  await new Promise(resolve => server.listen(0, '127.0.0.1', resolve))
  t.after(() => {
    server.closeAllConnections()
    server.close()
  })
  return streamAiChat('http://127.0.0.1:' + server.address().port + '/api',
    { message: '你好' }, 'mock-test', AbortSignal.timeout(3000), onText)
}

test('UTF-8 split, tool reset and lossless card ID', async t => {
  const parts = []
  const answer = await mockChat(t, (req, res) => {
    assert.equal(req.url, '/api/ai/chat/stream')
    assert.equal(req.headers.authorization, 'mock-test')
    const first = Buffer.from('{"type":"delta","text":"探店"}\n')
    res.write(first.subarray(0, first.length - 4))
    setImmediate(() => {
      res.write(first.subarray(first.length - 4))
      res.end('{"type":"reset"}\n{"type":"delta","text":"推荐"}\n' +
        '{"type":"done","data":{"reply":"推荐","recommendedShops":[{"shopId":396103418374008832}]}}')
    })
  }, text => parts.push(text))
  assert.deepEqual(parts, ['探店', '', '推荐'])
  assert.equal(answer.recommendedShops[0].shopId, '396103418374008832')
})

test('fallback overrides partial output', async t => {
  const answer = await mockChat(t, (_, res) => res.end(
    '{"type":"delta","text":"残稿"}\n{"type":"done","data":{"reply":"本地回答","fallbackReason":"TIMEOUT"}}\n'))
  assert.equal(answer.reply, '本地回答')
  assert.equal(answer.fallbackReason, 'TIMEOUT')
})

test('explicit error and incomplete stream reject', async t => {
  await assert.rejects(mockChat(t, (_, res) => res.end('{"type":"error","message":"限流"}\n')), /限流/)
  await assert.rejects(mockChat(t, (_, res) => res.end('{"type":"delta","text":"残稿"}\n')), /中断/)
})

test('done must be the last record, even when HTTP finishes later', async t => {
  await assert.rejects(mockChat(t, (_, res) => {
    res.write('{"type":"done","data":{"reply":"回答"}}\n')
    setImmediate(() => res.end('{"type":"delta","text":"多余内容"}\n'))
  }), /额外数据/)
})
