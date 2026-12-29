<template>
  <div class="sw-ai-root">
    <!-- Floating Launch Button -->
    <button
      v-if="!open"
      class="sw-ai-fab"
      type="button"
      title="SpotWave AI 智能本地生活助手"
      @click="openPanel"
    >
      <span class="sw-ai-fab-badge">AI</span>
      <span class="sw-ai-fab-label">本地助手</span>
    </button>

    <!-- Floating Chat Drawer Card -->
    <transition name="sw-ai-pop">
      <section v-if="open" class="sw-ai-panel" aria-label="SpotWave AI 助手">
        <header class="sw-ai-header">
          <div class="sw-ai-title-wrap">
            <span class="sw-ai-avatar">AI</span>
            <div>
              <div class="sw-ai-title">SpotWave 智能本地助手</div>
              <div class="sw-ai-subtitle">探店 RAG · 附近好店 · 秒杀券 & 订单查询</div>
            </div>
          </div>
          <div class="sw-ai-header-actions">
            <el-button link size="small" class="sw-ai-header-btn" :disabled="loading" @click="handleClear">清空</el-button>
            <el-button link size="small" class="sw-ai-header-btn" @click="open = false">收起</el-button>
          </div>
        </header>

        <!-- Quick Prompts -->
        <div class="sw-ai-chips">
          <button
            v-for="prompt in quickPrompts"
            :key="prompt"
            type="button"
            class="sw-ai-chip"
            :disabled="loading"
            @click="askPrompt(prompt)"
          >
            {{ prompt }}
          </button>
        </div>

        <!-- Messages Stream -->
        <div ref="messagesRef" class="sw-ai-messages">
          <div v-if="messages.length === 0" class="sw-ai-welcome">
            你好！我可以结合精选探店笔记与实时业务数据，帮你发现附近高分好店、查当前可抢秒杀券，或追踪你的订单与到券提醒订阅。
          </div>

          <div
            v-for="(item, idx) in messages"
            :key="idx"
            :class="['sw-ai-msg', item.role === 'user' ? 'is-user' : 'is-assistant']"
          >
            <div class="sw-ai-bubble">
              <div v-if="item.provider" class="sw-ai-source">
                {{ item.fallbackReason ? '本地检索 · SpotWave' : item.provider + ' · ' + item.model }}
              </div>
              <div v-if="item.fallbackReason" class="sw-ai-notice">
                {{ sourceNotice(item.fallbackReason) }}
              </div>
              <div class="sw-ai-text">{{ item.content }}</div>

              <!-- Tool Invocations & Provider Meta -->
              <div v-if="item.toolsInvoked?.length || item.ragSources?.length" class="sw-ai-meta">
                <span v-for="t in item.toolsInvoked || []" :key="t" class="sw-ai-tag">
                  Tool: {{ t }}
                </span>
                <span v-for="src in item.ragSources || []" :key="src" class="sw-ai-tag is-rag">
                  RAG: {{ src }}
                </span>
              </div>

              <!-- Clickable Recommended Shop Cards -->
              <div v-if="item.recommendedShops?.length" class="sw-ai-cards">
                <div
                  v-for="card in item.recommendedShops"
                  :key="card.shopId"
                  class="sw-ai-shop-card"
                  @click="goShopDetail(card.detailPath || `/shopDetail/${card.shopId}`)"
                >
                  <div class="sw-ai-shop-top">
                    <span class="sw-ai-shop-name">{{ card.shopName }}</span>
                    <span class="sw-ai-shop-score">{{ ((card.score || 45) / 10).toFixed(1) }} 分</span>
                  </div>
                  <div class="sw-ai-shop-sub">
                    <span>{{ card.area || '热门商圈' }}</span>
                    <span v-if="card.avgPrice">人均 ¥{{ Math.round(card.avgPrice / 100) }}</span>
                  </div>
                  <div class="sw-ai-shop-reason">{{ card.reason || '查看商户详情与秒杀券' }} →</div>
                </div>
              </div>
            </div>
          </div>

          <div v-if="loading" class="sw-ai-msg is-assistant">
            <div class="sw-ai-bubble sw-ai-text" :class="{ 'sw-ai-typing': !draft }">{{ draft || '正在检索探店笔记与实时数据…' }}</div>
          </div>
        </div>

        <!-- Composer -->
        <form class="sw-ai-composer" @submit.prevent="handleSend">
          <el-input
            v-model="inputText"
            placeholder="例如：推荐附近适合约会且人均 150 以内的安静餐厅"
            :disabled="loading"
            clearable
          />
          <el-button type="primary" native-type="submit" :loading="loading">发送</el-button>
        </form>
      </section>
    </transition>
  </div>
</template>

<script setup>
import { nextTick, ref, watch, onUnmounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { clearAiHistory, fetchAiHistory } from '@/api'
import { streamAiChat } from '@/api/aiStream'
import { useUserStore } from '@/stores/user'

const STORAGE_PREFIX = 'spotwave_ai_session_id:'
const DEFAULT_SHANGHAI_X = 121.4737
const DEFAULT_SHANGHAI_Y = 31.2304

const router = useRouter()
const userStore = useUserStore()

function sessionStorageKey(uid) {
  return `${STORAGE_PREFIX}${uid || 'guest'}`
}

function loadOrCreateSessionId(uid) {
  const key = sessionStorageKey(uid)
  if (!uid) return 'sw-' + crypto.randomUUID()
  const existing = localStorage.getItem(key)
  if (existing && /^[A-Za-z0-9_-]{4,64}$/.test(existing)) {
    return existing
  }
  const fresh = `sw-${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 6)}`
  localStorage.setItem(key, fresh)
  return fresh
}

const open = ref(false)
const loading = ref(false)
const inputText = ref('')
const messagesRef = ref(null)
const sessionId = ref(loadOrCreateSessionId(userStore.userId))
const messages = ref([])
let historyLoaded = false

const draft = ref('')
let activeChat
onUnmounted(() => {
  activeChat?.abort()
  activeChat = null
})

function sourceNotice(reason) {
  if (reason === 'NO_KEY') return '未配置 API Key，本次使用本地数据回答。'
  const cause = {
    AUTH: '模型鉴权失败',
    RATE_LIMIT: '模型服务限流',
    TIMEOUT: '模型请求超时',
    EMPTY_RESPONSE: '模型未返回有效回答',
    INVALID_RESPONSE: '模型响应格式异常'
  }[reason] || '模型服务暂不可用'
  return cause + '，已切换到本地检索。'
}

watch(
  [() => userStore.userId, () => userStore.token],
  ([newUid]) => {
    open.value = false
    inputText.value = ''
    activeChat?.abort()
    activeChat = null
    loading.value = false
    draft.value = ''
    messages.value = []
    historyLoaded = false
    sessionId.value = loadOrCreateSessionId(newUid)
  },
  { flush: 'sync' }
)

const quickPrompts = [
  '推荐附近适合约会且人均 150 以内的安静餐厅',
  '当前有哪些可抢的秒杀券？',
  '查一下我的个人订单和到券提醒订阅'
]

async function openPanel() {
  open.value = true
  if (!historyLoaded) {
    historyLoaded = true
    if (!userStore.isLoggedIn) {
      return
    }
    try {
      const id = sessionId.value
      const token = userStore.token
      const history = await fetchAiHistory(id)
      if (token !== userStore.token || sessionId.value !== id || messages.value.length) return
      if (Array.isArray(history) && history.length > 0) {
        messages.value = history.map((m) => ({
          role: m.role,
          content: m.content, provider: m.provider, model: m.model, fallbackReason: m.fallbackReason
        }))
        scrollToBottom()
      }
    } catch {
      // Ignore cold-start history fetch failures
    }
  }
}

async function askPrompt(text) {
  inputText.value = text
  await handleSend()
}

async function handleSend() {
  const question = inputText.value.trim()
  if (!question || loading.value) {
    return
  }
  inputText.value = ''
  messages.value.push({ role: 'user', content: question })
  scrollToBottom()

  loading.value = true
  const token = userStore.token
  const controller = new AbortController()
  activeChat = controller
  const timeout = setTimeout(() => controller.abort(), 65000)
  try {
    const result = await streamAiChat(import.meta.env.VITE_API_BASE || '/api', {
      sessionId: sessionId.value,
      message: question,
      x: DEFAULT_SHANGHAI_X,
      y: DEFAULT_SHANGHAI_Y
    }, token, controller.signal, text => {
      if (activeChat !== controller) return
      draft.value = text ? draft.value + text : ''
      scrollToBottom()
    })
    if (activeChat !== controller) return
    if (result.sessionId) {
      sessionId.value = result.sessionId
      if (userStore.userId) localStorage.setItem(sessionStorageKey(userStore.userId), result.sessionId)
    }
    messages.value.push({ ...result, role: 'assistant', content: result.reply })
  } catch (err) {
    if (activeChat !== controller) return
    if (err.status === 401 && userStore.token === token) {
      userStore.clearAuth()
      ElMessage.warning('登录已过期，请重新登录')
      return
    }
    messages.value.push({
      role: 'assistant',
      content: controller.signal.aborted ? '请求超时，请稍后重试。'
        : err instanceof SyntaxError ? '回答传输异常，请重试。' : err.message
    })
  } finally {
    clearTimeout(timeout)
    if (activeChat === controller) {
      activeChat = null
      draft.value = ''
      loading.value = false
      scrollToBottom()
    }
  }
}

async function handleClear() {
  const token = userStore.token
  if (userStore.isLoggedIn) {
    try {
      await clearAiHistory(sessionId.value)
    } catch {
      ElMessage.warning('会话清理未确认，请稍后重试')
      return
    }
    if (token !== userStore.token) return
  } else {
    sessionId.value = loadOrCreateSessionId(null)
  }
  messages.value = []
  ElMessage.success('已清空当前会话记忆')
}

function goShopDetail(path) {
  open.value = false
  router.push(path)
}

function scrollToBottom() {
  nextTick(() => {
    if (messagesRef.value) {
      messagesRef.value.scrollTop = messagesRef.value.scrollHeight
    }
  })
}
</script>

<style scoped>
.sw-ai-source { font-size: 12px; font-weight: 600; color: #11675e; margin-bottom: 4px; }
.sw-ai-notice { font-size: 12px; color: #875014; margin-bottom: 6px; }
.sw-ai-text { white-space: pre-wrap; overflow-wrap: anywhere; }
.sw-ai-root {
  position: fixed;
  right: 24px;
  bottom: 24px;
  z-index: 999;
}

.sw-ai-fab {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 12px 18px;
  border: none;
  border-radius: 999px;
  background: linear-gradient(135deg, #ff5a36, #ff8f3f);
  color: #fff;
  font-weight: 700;
  font-size: 14px;
  cursor: pointer;
  box-shadow: 0 12px 28px rgba(255, 90, 54, 0.35);
  transition: transform 0.18s ease, box-shadow 0.18s ease;
}

.sw-ai-fab:hover {
  transform: translateY(-2px);
  box-shadow: 0 16px 32px rgba(255, 90, 54, 0.44);
}

.sw-ai-fab-badge {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 24px;
  height: 24px;
  border-radius: 50%;
  background: rgba(255, 255, 255, 0.22);
  font-size: 12px;
}

.sw-ai-panel {
  width: min(400px, calc(100vw - 32px));
  height: min(580px, calc(100vh - 96px));
  display: flex;
  flex-direction: column;
  border-radius: 18px;
  background: #fff;
  border: 1px solid #f0e6e1;
  box-shadow: 0 24px 60px rgba(22, 18, 16, 0.18);
  overflow: hidden;
}

.sw-ai-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 14px 16px;
  background: linear-gradient(135deg, #ff5a36, #ff8f3f);
  color: #fff;
}

.sw-ai-title-wrap {
  display: flex;
  align-items: center;
  gap: 10px;
}

.sw-ai-avatar {
  width: 34px;
  height: 34px;
  border-radius: 10px;
  background: rgba(255, 255, 255, 0.22);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-weight: 800;
  font-size: 13px;
}

.sw-ai-title {
  font-size: 15px;
  font-weight: 700;
}

.sw-ai-subtitle {
  font-size: 11px;
  opacity: 0.9;
}

.sw-ai-header-btn {
  color: #fff !important;
  font-size: 12px;
}

.sw-ai-chips {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  padding: 10px 12px;
  background: #fff9f6;
  border-bottom: 1px solid #f4ebe6;
}

.sw-ai-chip {
  border: 1px solid #ffd5c9;
  background: #fff;
  color: #c94022;
  border-radius: 999px;
  padding: 4px 10px;
  font-size: 11px;
  cursor: pointer;
}

.sw-ai-chip:hover {
  background: #fff1ec;
}

.sw-ai-messages {
  flex: 1;
  padding: 14px;
  overflow-y: auto;
  display: flex;
  flex-direction: column;
  gap: 12px;
  background: #fcfbfa;
}

.sw-ai-welcome {
  font-size: 13px;
  line-height: 1.6;
  color: #5a514c;
  background: #fff;
  padding: 12px;
  border-radius: 12px;
  border: 1px solid #f1e8e4;
}

.sw-ai-msg {
  display: flex;
}

.sw-ai-msg.is-user {
  justify-content: flex-end;
}

.sw-ai-msg.is-assistant {
  justify-content: flex-start;
}

.sw-ai-bubble {
  max-width: 88%;
  padding: 10px 12px;
  border-radius: 14px;
  font-size: 13px;
  line-height: 1.55;
  white-space: pre-wrap;
}

.is-user .sw-ai-bubble {
  background: #ff5a36;
  color: #fff;
  border-bottom-right-radius: 4px;
}

.is-assistant .sw-ai-bubble {
  background: #fff;
  color: #2b2624;
  border: 1px solid #eee5e0;
  border-bottom-left-radius: 4px;
}

.sw-ai-typing {
  color: #8c7f79;
  font-style: italic;
}

.sw-ai-meta {
  margin-top: 8px;
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
}

.sw-ai-tag {
  font-size: 10px;
  padding: 2px 6px;
  border-radius: 6px;
  background: #f4f1ff;
  color: #5b47c2;
}

.sw-ai-tag.is-rag {
  background: #fff3eb;
  color: #c94d23;
}

.sw-ai-cards {
  margin-top: 10px;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.sw-ai-shop-card {
  padding: 9px 10px;
  border-radius: 10px;
  background: #fff8f5;
  border: 1px solid #ffe0d6;
  cursor: pointer;
  transition: border-color 0.15s ease, transform 0.15s ease;
}

.sw-ai-shop-card:hover {
  border-color: #ff5a36;
  transform: translateX(2px);
}

.sw-ai-shop-top {
  display: flex;
  justify-content: space-between;
  font-weight: 700;
  font-size: 13px;
  color: #231e1c;
}

.sw-ai-shop-score {
  color: #ff5a36;
}

.sw-ai-shop-sub {
  display: flex;
  gap: 10px;
  margin-top: 3px;
  font-size: 11px;
  color: #776c67;
}

.sw-ai-shop-reason {
  margin-top: 4px;
  font-size: 11px;
  color: #d94c26;
  font-weight: 600;
}

.sw-ai-composer {
  display: flex;
  gap: 8px;
  padding: 10px 12px;
  border-top: 1px solid #f0e6e1;
  background: #fff;
}

.sw-ai-pop-enter-active,
.sw-ai-pop-leave-active {
  transition: opacity 0.18s ease, transform 0.18s ease;
}

.sw-ai-pop-enter-from,
.sw-ai-pop-leave-to {
  opacity: 0;
  transform: translateY(10px) scale(0.97);
}
</style>
