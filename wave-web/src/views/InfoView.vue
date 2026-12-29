<template>
  <div class="sw-container">
    <el-empty v-if="!userStore.isLoggedIn" description="您尚未登录 SpotWave">
      <el-button type="primary" round @click="router.push('/login')">前往登录</el-button>
    </el-empty>

    <template v-else>
      <section class="sw-card profile-banner">
        <div class="profile-left">
          <el-avatar :size="72" :src="profile?.icon">
            {{ (profile?.nickName || 'W').slice(0, 1) }}
          </el-avatar>
          <div>
            <div class="name-row">
              <h1>{{ profile?.nickName || userStore.userInfo?.nickName }}</h1>
              <span class="sw-vip-badge">VIP{{ profile?.level ?? userStore.memberLevel }}</span>
            </div>
            <p class="bio">{{ profile?.introduce || '记录城市里的每一份心动好味' }}</p>
            <div class="stats-row">
              <span>城市：{{ profile?.city || '未设置' }}</span>
              <span>关注 {{ profile?.followee || 0 }}</span>
              <span>粉丝 {{ profile?.fans || 0 }}</span>
              <span>当月连续签到 <strong>{{ profile?.continuousSignDays || 0 }}</strong> 天</span>
            </div>
          </div>
        </div>

        <div class="profile-actions">
          <el-button type="primary" round :loading="signing" @click="handleSignIn">
            每日签到 (BitMap)
          </el-button>
          <el-button plain round @click="router.push('/InfoEdit')">编辑资料</el-button>
        </div>
      </section>

      <section class="sw-card tabs-panel">
        <el-tabs v-model="activeTab" @tab-change="onTabChange">
          <!-- Tab 1: Orders with Cancel Action -->
          <el-tab-pane label="我的秒杀订单" name="orders">
            <div v-if="orderFailures" role="status">
              订单更新失败，{{ orderFailures < 3 ? '将自动重试' : '请重新查询' }}
              <el-button size="small" @click="refreshOrders">重新查询</el-button>
            </div>
            <el-empty v-else-if="!orders.length" :description="ordersLoaded ? '暂无优惠券订单' : '订单加载中…'" />
            <div v-if="orders.length" class="order-list">
              <div v-for="ord in orders" :key="ord.id" class="order-item">
                <div class="order-main">
                  <div class="order-top">
                    <span class="order-title">{{ ord.voucherTitle }}</span>
                    <el-tag :type="orderTagType(ord.status)" size="small">{{ ord.statusDesc }}</el-tag>
                    <el-tag type="info" effect="plain" size="small">对账：{{ ord.reconciliationStatusDesc }}</el-tag>
                  </div>
                  <div class="order-meta">
                    <span>Snowflake 订单号：<code>{{ ord.id }}</code></span>
                    <span>{{ ord.status === 1 ? '待支付' : '券售价' }} <strong class="sw-price">¥{{ (Number(ord.payValue || 0) / 100).toFixed(2) }}</strong></span>
                    <span>下单时间：{{ ord.createTime }}</span>
                  </div>
                </div>
                <div class="order-ops">
                  <el-button
                    v-if="ord.status === 1"
                    type="success"
                    size="small"
                    :loading="payingId === ord.id"
                    @click="handleSimulatePay(ord)"
                  >
                    模拟支付
                  </el-button>
                  <el-button
                    v-if="ord.status === 1"
                    type="danger"
                    plain
                    size="small"
                    :loading="cancellingId === ord.id"
                    @click="handleCancelOrder(ord)"
                  >
                    取消订单
                  </el-button>
                  <el-button
                    v-if="ord.status === 2"
                    type="warning"
                    plain
                    size="small"
                    :loading="cancellingId === ord.id"
                    @click="handleRefundOrder(ord)"
                  >
                    申请退款
                  </el-button>
                  <el-button v-if="ord.shopId" size="small" @click="router.push(`/shopDetail/${ord.shopId}`)">
                    查看商户
                  </el-button>
                </div>
              </div>
            </div>
          </el-tab-pane>

          <!-- Tab 2: My Blogs -->
          <el-tab-pane label="我的探店笔记" name="blogs">
            <el-empty v-if="myBlogs.length === 0" description="还没有发布过探店笔记">
              <el-button type="primary" round @click="router.push('/blogEdit')">去发布第一篇</el-button>
            </el-empty>
            <div v-else class="mini-blog-grid">
              <div
                v-for="b in myBlogs"
                :key="b.id"
                class="mini-blog-card"
                @click="router.push(`/blogDetail/${b.id}`)"
              >
                <img :src="firstImage(b.images)" :alt="b.title" />
                <div class="mini-title">{{ b.title }}</div>
                <div class="mini-meta">♥ {{ b.liked || 0 }} · 评论 {{ b.comments || 0 }}</div>
              </div>
            </div>
          </el-tab-pane>

          <!-- Tab 3: Follow Feed Scroll Pagination -->
          <el-tab-pane label="关注动态 (Feed流)" name="feed">
            <el-empty v-if="feedBlogs.length === 0" description="关注的博主暂无新动态" />
            <div v-else class="mini-blog-grid">
              <div
                v-for="b in feedBlogs"
                :key="b.id"
                class="mini-blog-card"
                @click="router.push(`/blogDetail/${b.id}`)"
              >
                <img :src="firstImage(b.images)" :alt="b.title" />
                <div class="mini-title">{{ b.title }}</div>
                <div class="mini-meta">{{ b.name }} · ♥ {{ b.liked || 0 }}</div>
              </div>
            </div>
            <div v-if="feedBlogs.length > 0" class="feed-more">
              <el-button round size="small" :loading="loadingFeed" @click="loadFollowFeed(false)">
                滚动加载更多动态
              </el-button>
            </div>
          </el-tab-pane>

          <!-- Tab 4: My Restock Subscriptions -->
          <el-tab-pane label="我的到券提醒" name="subscriptions">
            <el-empty v-if="subscriptions.length === 0" description="暂无售罄到券提醒订阅" />
            <div v-else class="sub-list">
              <div v-for="sub in subscriptions" :key="sub.voucherId" class="sub-item">
                <div>
                  <strong>优惠券 ID：{{ sub.voucherId }}</strong>
                  <div class="sub-meta">
                    状态：{{ sub.statusDesc }} · 当前队列 {{ sub.subscriberCount || 0 }} 人
                  </div>
                </div>
                <el-button
                  v-if="sub.subscribed"
                  type="warning"
                  plain
                  size="small"
                  @click="handleUnsubscribe(sub)"
                >
                  取消提醒
                </el-button>
              </div>
            </div>
          </el-tab-pane>
        </el-tabs>
      </section>
    </template>
  </div>
</template>

<script setup>
import { ref, onMounted, onUnmounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  fetchMyProfile,
  dailySignIn,
  fetchMyOrders,
  cancelVoucherOrder,
  simulatePayOrder,
  refundVoucherOrder,
  fetchMyBlogs,
  fetchFollowFeed,
  fetchMySubscriptions,
  unsubscribeVoucherRestock
} from '@/api'
import { useUserStore } from '@/stores/user'

const router = useRouter()
const userStore = useUserStore()

const activeTab = ref('orders')
const profile = ref(null)
const orders = ref([])
const ordersLoaded = ref(false)
const orderFailures = ref(0)
const myBlogs = ref([])
const feedBlogs = ref([])
const subscriptions = ref([])
const signing = ref(false)
const cancellingId = ref('')
const payingId = ref('')
const loadingFeed = ref(false)
const feedCursor = ref({ lastId: Date.now(), offset: 0 })

function firstImage(images) {
  if (!images) return 'https://images.unsplash.com/photo-1555396273-367ea4eb4db5?w=600'
  return images.split(',')[0]
}

function orderTagType(status) {
  if (status === 1) return 'warning'
  if (status === 2 || status === 6) return 'success'
  if (status === 3 || status === 4) return 'info'
  return 'danger'
}

async function handleSimulatePay(order) {
  payingId.value = order.id
  try {
    const res = await simulatePayOrder(order.id, 1)
    if (res) {
      orders.value = orders.value.map(o => o.id === order.id
        ? { ...o, status: res.status, statusDesc: res.statusDesc } : o)
    }
    ElMessage.success('模拟支付成功（已完成 HMAC 验签与 CAS 状态流转）')
  } finally {
    payingId.value = ''
  }
}

async function handleRefundOrder(order) {
  try {
    await ElMessageBox.confirm(`确定对已支付订单 ${order.id} 申请退款并释放库存吗？`, '申请退款确认', { type: 'warning' })
  } catch {
    return
  }
  cancellingId.value = order.id
  try {
    const updated = await refundVoucherOrder(order.id, '用户主动申请退款')
    if (updated) {
      orders.value = orders.value.map(o => o.id === order.id ? updated : o)
    }
    ElMessage.success('退款成功，库存已自动回补')
  } finally {
    cancellingId.value = ''
  }
}

async function handleSignIn() {
  signing.value = true
  try {
    const days = await dailySignIn()
    if (profile.value) {
      profile.value.continuousSignDays = days
    }
    ElMessage.success(`签到成功！当月已连续签到 ${days} 天`)
  } finally {
    signing.value = false
  }
}

async function handleCancelOrder(order) {
  try {
    await ElMessageBox.confirm(
      `确定取消订单 ${order.id} 吗？取消后将立即回补库存并自动通知排队订阅用户。`,
      '取消订单确认',
      { type: 'warning' }
    )
  } catch {
    return
  }
  cancellingId.value = order.id
  try {
    const updated = await cancelVoucherOrder({ orderId: order.id, reason: '用户主动取消订单' })
    if (updated) {
      orders.value = orders.value.map(o => o.id === order.id ? updated : o)
    }
    ElMessage.success('订单已取消，库存已回补')
  } finally {
    cancellingId.value = ''
  }
}

async function loadFollowFeed(reset) {
  loadingFeed.value = true
  try {
    if (reset) {
      feedCursor.value = { lastId: Date.now(), offset: 0 }
      feedBlogs.value = []
    }
    const res = await fetchFollowFeed(feedCursor.value.lastId, feedCursor.value.offset)
    if (res?.list?.length) {
      feedBlogs.value.push(...res.list)
      feedCursor.value = { lastId: res.minTime, offset: res.offset }
    } else if (!reset) {
      ElMessage.info('没有更多关注动态了')
    }
  } finally {
    loadingFeed.value = false
  }
}

async function handleUnsubscribe(sub) {
  await unsubscribeVoucherRestock(sub.voucherId)
  ElMessage.info('已取消到券提醒')
  subscriptions.value = (await fetchMySubscriptions()) || []
}

let orderTimer
let refreshingOrders = false

async function refreshOrders() {
  if (!userStore.isLoggedIn || document.hidden || activeTab.value !== 'orders' ||
      refreshingOrders || payingId.value || cancellingId.value) return
  const session = userStore.token
  const previous = orders.value
  refreshingOrders = true
  try {
    const list = await fetchMyOrders()
    // Avoid overwriting a payment, refund or cancellation completed during this request.
    if (session === userStore.token && previous === orders.value) {
      orders.value = list || []
      ordersLoaded.value = true
      orderFailures.value = 0
    }
  } catch {
    if (session === userStore.token && previous === orders.value) orderFailures.value++
  } finally {
    refreshingOrders = false
  }
}

function refreshPendingOrders() {
  if (orderFailures.value >= 3) return
  if (orderFailures.value || orders.value.some(o => o.status === 1 || o.reconciliationStatus === 0)) {
    refreshOrders()
  }
}

async function onTabChange(name) {
  if (name === 'orders') {
    await refreshOrders()
  } else if (name === 'blogs') {
    myBlogs.value = (await fetchMyBlogs(1)) || []
  } else if (name === 'feed' && feedBlogs.value.length === 0) {
    await loadFollowFeed(true)
  } else if (name === 'subscriptions') {
    subscriptions.value = (await fetchMySubscriptions()) || []
  }
}

onMounted(async () => {
  if (!userStore.isLoggedIn) return
  orderTimer = setInterval(refreshPendingOrders, 15000)
  document.addEventListener('visibilitychange', refreshOrders)
  refreshOrders()
  const prof = await fetchMyProfile().catch(() => null)
  profile.value = prof
  if (prof) {
    userStore.updateUser({ nickName: prof.nickName, icon: prof.icon, level: prof.level })
  }
})

onUnmounted(() => {
  clearInterval(orderTimer)
  document.removeEventListener('visibilitychange', refreshOrders)
})
</script>

<style scoped>
.profile-banner {
  padding: 24px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 18px;
  flex-wrap: wrap;
  margin-bottom: 20px;
}
.profile-left {
  display: flex;
  align-items: center;
  gap: 16px;
}
.name-row {
  display: flex;
  align-items: center;
  gap: 10px;
}
.name-row h1 {
  margin: 0;
  font-size: 22px;
}
.bio {
  margin: 6px 0;
  font-size: 13px;
  color: var(--sw-muted);
}
.stats-row {
  display: flex;
  gap: 16px;
  flex-wrap: wrap;
  font-size: 13px;
  color: var(--sw-muted);
}
.profile-actions {
  display: flex;
  gap: 10px;
}
.tabs-panel {
  padding: 20px;
}
.order-list, .sub-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.order-item, .sub-item {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 14px;
  flex-wrap: wrap;
  padding: 16px;
  border: 1px solid var(--sw-border);
  border-radius: 12px;
  background: var(--sw-bg);
}
.order-top {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.order-title {
  font-weight: 700;
  font-size: 15px;
}
.order-meta, .sub-meta {
  margin-top: 8px;
  display: flex;
  gap: 14px;
  flex-wrap: wrap;
  font-size: 12px;
  color: var(--sw-muted);
}
.order-ops {
  display: flex;
  gap: 8px;
}
.mini-blog-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(220px, 1fr));
  gap: 14px;
}
.mini-blog-card {
  border: 1px solid var(--sw-border);
  border-radius: 12px;
  overflow: hidden;
  cursor: pointer;
  background: #fff;
}
.mini-blog-card img {
  width: 100%;
  height: 150px;
  object-fit: cover;
}
.mini-title {
  padding: 10px 12px 4px;
  font-weight: 600;
  font-size: 14px;
}
.mini-meta {
  padding: 0 12px 12px;
  font-size: 12px;
  color: var(--sw-muted);
}
.feed-more {
  margin-top: 18px;
  text-align: center;
}
</style>
