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
            <el-button link size="small" class="sw-ai-header-btn" @click="handleClear">清空</el-button>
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
            <div class="sw-ai-bubble sw-ai-typing">正在检索探店笔记与实时数据...</div>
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
import { nextTick, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { clearAiHistory, fetchAiHistory, sendAiChat } from '@/api'

const STORAGE_KEY = 'spotwave_ai_session_id'
const router = useRouter()

const open = ref(false)
const loading = ref(false)
const inputText = ref('')
const messagesRef = ref(null)
const sessionId = ref(localStorage.getItem(STORAGE_KEY) || `sw-${Date.now().toString(36)}`)
const messages = ref([])
let historyLoaded = false

const quickPrompts = [
  '推荐附近适合约会且人均 150 以内的安静餐厅',
  '当前有哪些可抢的秒杀券？',
  '查一下我的个人订单和到券提醒订阅'
]

async function openPanel() {
  open.value = true
  if (!historyLoaded) {
    historyLoaded = true
    try {
      const history = await fetchAiHistory(sessionId.value)
      if (Array.isArray(history) && history.length > 0) {
        messages.value = history.map((m) => ({
          role: m.role,
          content: m.content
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
  try {
    const res = await sendAiChat({
      sessionId: sessionId.value,
      message: question,
      x: 120.15,
      y: 30.25
    })
    if (res?.sessionId) {
      sessionId.value = res.sessionId
      localStorage.setItem(STORAGE_KEY, res.sessionId)
    }
    messages.value.push({
      role: 'assistant',
      content: res?.reply || '暂时未能生成推荐，请稍后重试。',
      toolsInvoked: res?.toolsInvoked || [],
      ragSources: res?.ragSources || [],
      recommendedShops: res?.recommendedShops || []
    })
  } catch (err) {
    messages.value.push({
      role: 'assistant',
      content: err?.message || 'AI 助手当前请求受限或服务不可用，请稍后重试。'
    })
  } finally {
    loading.value = false
    scrollToBottom()
  }
}

async function handleClear() {
  try {
    await clearAiHistory(sessionId.value)
  } catch {
    // Still clear local UI view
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
