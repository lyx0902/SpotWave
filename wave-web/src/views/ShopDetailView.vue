<template>
  <div class="sw-container">
    <el-skeleton v-if="loading" :rows="6" animated />
    <template v-else-if="shop">
      <section class="shop-hero sw-card">
        <img class="shop-banner" :src="firstImage(shop.images)" :alt="shop.name" />
        <div class="shop-detail-meta">
          <div class="meta-header">
            <h1>{{ shop.name }}</h1>
            <span class="score-pill">★ {{ ((shop.score || 45) / 10).toFixed(1) }}</span>
          </div>
          <p class="meta-line">{{ shop.area }} · {{ shop.address }}</p>
          <p class="meta-line">
            人均 <strong>¥{{ ((shop.avgPrice || 0) / 100).toFixed(0) }}</strong>
            · 累计销量 {{ shop.sold || 0 }}
            · 营业时间 {{ shop.openHours || '10:00-22:00' }}
          </p>
        </div>
      </section>

      <div class="detail-columns">
        <!-- Left: Vouchers & Seckill -->
        <section class="voucher-panel">
          <div class="panel-header">
            <h2>优惠券与高并发限时秒杀</h2>
            <el-button size="small" plain @click="loadVouchers">刷新实时库存</el-button>
          </div>

          <el-empty v-if="vouchers.length === 0" description="该商户暂未发布优惠券" />
          <div v-else class="voucher-list">
            <div v-for="v in vouchers" :key="v.id" class="voucher-card sw-card" :class="{ seckill: v.type === 1 }">
              <div class="voucher-main">
                <div class="voucher-tags">
                  <el-tag v-if="v.type === 1" type="danger" effect="dark" size="small">限时秒杀</el-tag>
                  <el-tag v-else type="info" size="small">代金券</el-tag>
                  <span v-if="v.minLevel > 0" class="sw-vip-badge">VIP{{ v.minLevel }}+ 专享</span>
                  <span v-if="v.type === 1" class="stock-tag" :class="{ empty: (v.stock || 0) <= 0 }">
                    {{ (v.stock || 0) > 0 ? `剩余 ${v.stock} 张` : '已抢光' }}
                  </span>
                </div>
                <h3>{{ v.title }}</h3>
                <p class="sub">{{ v.subTitle }}</p>
                <p class="rules">{{ v.rules }}</p>
                <p v-if="v.type === 1 && v.beginTime" class="time-window">
                  活动时间：{{ v.beginTime }} 至 {{ v.endTime }}
                </p>
              </div>

              <div class="voucher-cta">
                <div class="price-box">
                  <span class="pay sw-price">¥{{ (Number(v.payValue || 0) / 100).toFixed(2) }}</span>
                  <span class="orig">原价 ¥{{ (Number(v.actualValue || 0) / 100).toFixed(2) }}</span>
                </div>

                <!-- Seckill vs Sold-out Subscribe Toggle -->
                <template v-if="v.type === 1">
                  <el-button
                    v-if="(v.stock || 0) > 0"
                    type="primary"
                    round
                    :loading="grabbingId === v.id"
                    @click="handleSeckill(v)"
                  >
                    立即抢购
                  </el-button>
                  <div v-else class="subscribe-box">
                    <el-button
                      :type="v.subscribed ? 'success' : 'warning'"
                      :plain="v.subscribed"
                      round
                      :loading="subscribingId === v.id"
                      @click="handleToggleSubscribe(v)"
                    >
                      {{ v.subscribed ? '已订阅到券提醒（点击取消）' : '到券提醒' }}
                    </el-button>
                    <span class="sub-count">已有 {{ v.subscriberCount || 0 }} 人订阅补库提醒</span>
                  </div>
                </template>
                <el-button v-else type="primary" plain round @click="ElMessage.info('普通代金券请至门店直接核销')">
                  到店使用
                </el-button>
              </div>
            </div>
          </div>
        </section>

        <!-- Right: Shop Daily Top Buyers Leaderboard -->
        <aside class="sidebar-panel">
          <div class="sw-card top-buyers-card">
            <h3>今日店铺 Top 买家榜</h3>
            <p class="top-desc">基于 Redis ZSet 按日实时聚合，自动归档</p>
            <el-empty v-if="topBuyers.length === 0" :image-size="60" description="今日暂无下单榜单" />
            <ul v-else class="buyer-list">
              <li v-for="buyer in topBuyers" :key="buyer.userId" class="buyer-item">
                <span class="rank-badge" :class="'r-' + buyer.rank">{{ buyer.rank }}</span>
                <el-avatar :size="30" :src="buyer.icon">{{ (buyer.nickName || 'W').slice(0, 1) }}</el-avatar>
                <div class="buyer-meta">
                  <span class="buyer-name">{{ buyer.nickName }}</span>
                  <span class="sw-vip-badge">VIP{{ buyer.level || 0 }}</span>
                </div>
                <span class="buyer-count">{{ buyer.orderCount }} 单</span>
              </li>
            </ul>
          </div>
        </aside>
      </div>
    </template>

    <!-- Seckill Async Polling Modal -->
    <el-dialog
      v-model="pollDialog.visible"
      :title="pollDialog.title"
      width="420px"
      :close-on-click-modal="pollDialog.finished"
      :show-close="pollDialog.finished"
      center
    >
      <div class="poll-body">
        <div v-if="!pollDialog.finished" class="poll-spinner">
          <el-icon class="is-loading" :size="38" color="#ff5a36"><Loading /></el-icon>
          <p class="poll-msg">{{ pollDialog.message }}</p>
          <p class="poll-sub">订单号：{{ pollDialog.orderId }}（正在等待分布式落库确认...）</p>
        </div>
        <el-result
          v-else
          :icon="pollDialog.confirmed ? 'success' : 'error'"
          :title="pollDialog.confirmed ? '抢购成功！' : '抢购未完成'"
          :sub-title="pollDialog.message"
        >
          <template #extra>
            <p v-if="pollDialog.orderId" class="order-id-line">Snowflake 订单号：{{ pollDialog.orderId }}</p>
            <el-button v-if="pollDialog.confirmed" type="primary" @click="goMyOrders">查看我的订单</el-button>
            <el-button @click="pollDialog.visible = false">关闭</el-button>
          </template>
        </el-result>
      </div>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted, onUnmounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Loading } from '@element-plus/icons-vue'
import {
  fetchShopDetail,
  fetchShopVouchers,
  fetchShopTopBuyers,
  acquireSeckillToken,
  submitSeckillOrder,
  pollSeckillOrderResult,
  subscribeVoucherRestock,
  unsubscribeVoucherRestock
} from '@/api'
import { useUserStore } from '@/stores/user'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const shopId = String(route.params.id || route.query.id || '1')
const loading = ref(true)
const shop = ref(null)
const vouchers = ref([])
const topBuyers = ref([])
const grabbingId = ref('')
const subscribingId = ref('')
let pollTimer = null
let pollActive = false

const pollDialog = reactive({
  visible: false,
  title: '抢购处理中',
  orderId: '',
  message: '正在校验资格并排队异步创建分片订单，请稍候...',
  finished: false,
  confirmed: false
})

function firstImage(images) {
  if (!images) return 'https://images.unsplash.com/photo-1555396273-367ea4eb4db5?w=800'
  return images.split(',')[0]
}

async function loadVouchers() {
  vouchers.value = (await fetchShopVouchers(shopId)) || []
}

async function loadAll() {
  loading.value = true
  try {
    const [s, v, buyers] = await Promise.all([
      fetchShopDetail(shopId),
      fetchShopVouchers(shopId),
      fetchShopTopBuyers(shopId, 10)
    ])
    shop.value = s
    vouchers.value = v || []
    topBuyers.value = buyers || []
  } finally {
    loading.value = false
  }
}

async function handleSeckill(voucher) {
  if (!userStore.isLoggedIn) {
    ElMessage.warning('请先登录后参与秒杀')
    router.push('/login')
    return
  }
  grabbingId.value = voucher.id
  try {
    // 1. Acquire front-loaded seckill access token
    const tokenRes = await acquireSeckillToken(voucher.id)
    // 2. Submit seckill order (returns lossless Snowflake String orderId via json-bigint)
    const orderId = await submitSeckillOrder({
      voucherId: voucher.id,
      accessToken: tokenRes?.accessToken || ''
    })
    openPollingModal(String(orderId))
  } finally {
    grabbingId.value = ''
  }
}

function openPollingModal(orderId) {
  clearPollTimer()
  pollActive = true
  pollDialog.visible = true
  pollDialog.title = '抢购处理中'
  pollDialog.orderId = orderId
  pollDialog.message = '请求已受理，正在等待分片订单落库确认...'
  pollDialog.finished = false
  pollDialog.confirmed = false

  let attempts = 0
  const maxAttempts = 20

  const pollOnce = async () => {
    if (!pollActive || pollDialog.finished) {
      return
    }
    attempts += 1
    try {
      const res = await pollSeckillOrderResult(orderId)
      if (!pollActive) return
      if (res?.confirmed || res?.state === 'CONFIRMED') {
        clearPollTimer()
        pollDialog.title = '抢购结果'
        pollDialog.finished = true
        pollDialog.confirmed = true
        pollDialog.message = res.message || '订单已成功落库，可在个人中心查看或取消'
        loadVouchers()
        fetchShopTopBuyers(shopId, 10).then((b) => { topBuyers.value = b || [] })
        return
      }
      if (['FAILED', 'CANCELLED', 'TIMEOUT_CLOSED', 'REFUNDED'].includes(res?.state)) {
        clearPollTimer()
        pollDialog.title = '抢购结果'
        pollDialog.finished = true
        pollDialog.confirmed = false
        pollDialog.message = res.message || '抢购失败，库存资格已自动回滚'
        loadVouchers()
        return
      }
    } catch {
      // Keep polling within attempts budget on transient error
    }
    if (!pollActive) return
    if (attempts >= maxAttempts) {
      clearPollTimer()
      pollDialog.title = '抢购排队超时'
      pollDialog.finished = true
      pollDialog.confirmed = false
      pollDialog.message = '订单仍在异步确认中，请稍后前往“个人中心 - 我的订单”核实最终状态'
      return
    }
    pollTimer = setTimeout(pollOnce, 700)
  }

  pollOnce()
}

function clearPollTimer() {
  pollActive = false
  if (pollTimer) {
    clearTimeout(pollTimer)
    pollTimer = null
  }
}

async function handleToggleSubscribe(voucher) {
  if (!userStore.isLoggedIn) {
    ElMessage.warning('请先登录后设置到券提醒')
    router.push('/login')
    return
  }
  subscribingId.value = voucher.id
  try {
    let statusVo
    if (voucher.subscribed) {
      statusVo = await unsubscribeVoucherRestock(voucher.id)
      ElMessage.info('已取消该优惠券的到券提醒')
    } else {
      statusVo = await subscribeVoucherRestock({ voucherId: voucher.id, shopId: shop.value?.id })
      ElMessage.success('订阅成功！商家补库或他人取消释放库存后将第一时间通知您')
    }
    voucher.subscribed = Boolean(statusVo?.subscribed)
    voucher.subscriberCount = statusVo?.subscriberCount ?? voucher.subscriberCount
  } finally {
    subscribingId.value = ''
  }
}

function goMyOrders() {
  pollDialog.visible = false
  router.push('/InfoHtml')
}

onMounted(loadAll)
onUnmounted(clearPollTimer)
</script>

<style scoped>
.shop-hero {
  display: flex;
  gap: 20px;
  padding: 20px;
  margin-bottom: 22px;
  flex-wrap: wrap;
}
.shop-banner {
  width: 260px;
  height: 176px;
  border-radius: 12px;
  object-fit: cover;
}
.shop-detail-meta {
  flex: 1;
  min-width: 240px;
}
.meta-header {
  display: flex;
  align-items: center;
  gap: 12px;
}
.meta-header h1 {
  margin: 0;
  font-size: 24px;
}
.score-pill {
  background: #fef3c7;
  color: #b45309;
  font-weight: 700;
  padding: 4px 10px;
  border-radius: 999px;
  font-size: 13px;
}
.meta-line {
  margin: 10px 0 0;
  font-size: 14px;
  color: var(--sw-muted);
}
.detail-columns {
  display: grid;
  grid-template-columns: 1fr 310px;
  gap: 20px;
}
@media (max-width: 860px) {
  .detail-columns {
    grid-template-columns: 1fr;
  }
}
.panel-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 14px;
}
.panel-header h2 {
  margin: 0;
  font-size: 19px;
}
.voucher-list {
  display: flex;
  flex-direction: column;
  gap: 14px;
}
.voucher-card {
  padding: 18px;
  display: flex;
  justify-content: space-between;
  gap: 16px;
  flex-wrap: wrap;
}
.voucher-card.seckill {
  border-left: 4px solid var(--sw-primary);
}
.voucher-main {
  flex: 1;
  min-width: 220px;
}
.voucher-tags {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  margin-bottom: 8px;
}
.stock-tag {
  font-size: 12px;
  font-weight: 600;
  color: var(--sw-success);
}
.stock-tag.empty {
  color: #ef4444;
}
.voucher-main h3 {
  margin: 0 0 6px;
  font-size: 16px;
}
.sub, .rules, .time-window {
  margin: 4px 0 0;
  font-size: 13px;
  color: var(--sw-muted);
}
.voucher-cta {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  justify-content: center;
  gap: 10px;
  min-width: 150px;
}
.price-box {
  text-align: right;
}
.pay {
  font-size: 22px;
  display: block;
}
.orig {
  font-size: 12px;
  color: var(--sw-muted);
  text-decoration: line-through;
}
.subscribe-box {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 4px;
}
.sub-count {
  font-size: 11px;
  color: var(--sw-muted);
}
.top-buyers-card {
  padding: 18px;
}
.top-buyers-card h3 {
  margin: 0 0 4px;
}
.top-desc {
  margin: 0 0 14px;
  font-size: 12px;
  color: var(--sw-muted);
}
.buyer-list {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.buyer-item {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 13px;
}
.rank-badge {
  width: 22px;
  height: 22px;
  border-radius: 6px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-weight: 700;
  background: #f1f5f9;
  color: var(--sw-muted);
}
.rank-badge.r-1 { background: #fef3c7; color: #b45309; }
.rank-badge.r-2 { background: #e2e8f0; color: #334155; }
.rank-badge.r-3 { background: #ffedd5; color: #c2410c; }
.buyer-meta {
  flex: 1;
  display: flex;
  align-items: center;
  gap: 6px;
}
.buyer-count {
  font-weight: 700;
  color: var(--sw-primary);
}
.poll-body {
  text-align: center;
  padding: 10px 0;
}
.poll-msg {
  margin: 14px 0 6px;
  font-weight: 600;
}
.poll-sub, .order-id-line {
  font-size: 12px;
  color: var(--sw-muted);
  word-break: break-all;
}
</style>
