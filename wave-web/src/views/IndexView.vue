<template>
  <div class="sw-container">
    <section class="hero sw-card">
      <div class="hero-copy">
        <span class="hero-tag">SpotWave 本地生活精选</span>
        <h1>发现城市人气好店，抢购高并发限时秒杀券</h1>
        <p>融合多级缓存、GEO 附近定位与分布式一致性保障，畅享流畅探店与秒杀体验。</p>
      </div>
      <div class="hero-search">
        <el-input
          v-model="keyword"
          size="large"
          placeholder="搜索商圈、商户名称或特色菜品..."
          clearable
          @keyup.enter="goSearch"
        >
          <template #append>
            <el-button type="primary" @click="goSearch">搜索好店</el-button>
          </template>
        </el-input>
      </div>
    </section>

    <section class="category-grid">
      <div
        v-for="item in shopTypes"
        :key="item.id"
        class="cat-tile sw-card"
        @click="router.push({ path: '/shopList', query: { typeId: item.id, typeName: item.name } })"
      >
        <div class="cat-icon">{{ item.name.slice(0, 1) }}</div>
        <span>{{ item.name }}</span>
      </div>
    </section>

    <section v-if="featuredVouchers.length > 0" class="seckill-showcase">
      <div class="section-head">
        <h2>限时秒杀精选</h2>
        <div class="section-actions">
          <el-button type="danger" plain round size="small" @click="router.push('/shopList')">
            更多发券商户 →
          </el-button>
        </div>
      </div>
      <div class="seckill-grid">
        <article
          v-for="v in featuredVouchers"
          :key="v.id"
          class="seckill-card sw-card"
          @click="router.push(`/shopDetail/${v.shopId}`)"
        >
          <div class="seckill-tags">
            <el-tag type="danger" effect="dark" size="small">限时秒杀</el-tag>
            <span v-if="v.minLevel > 0" class="sw-vip-badge">VIP{{ v.minLevel }}+</span>
            <span class="seckill-stock" :class="{ soldout: (v.stock || 0) <= 0 }">
              {{ (v.stock || 0) > 0 ? `余 ${v.stock} 张` : '已抢光 · 可订阅' }}
            </span>
          </div>
          <h3 class="seckill-title">{{ v.title }}</h3>
          <p class="seckill-sub">{{ v.subTitle || '高并发原子扣减 · 一人一单保障' }}</p>
          <div class="seckill-bottom">
            <div class="seckill-prices">
              <span class="sw-price seckill-pay">¥{{ (Number(v.payValue || 0) / 100).toFixed(2) }}</span>
              <span class="seckill-orig">¥{{ (Number(v.actualValue || 0) / 100).toFixed(2) }}</span>
            </div>
            <el-button
              :type="(v.stock || 0) > 0 ? 'primary' : 'warning'"
              :plain="(v.stock || 0) <= 0"
              size="small"
              round
            >
              {{ (v.stock || 0) > 0 ? '去抢购' : '到券提醒' }}
            </el-button>
          </div>
        </article>
      </div>
    </section>

    <section class="section-head">
      <h2>热门探店笔记</h2>
      <div class="section-actions">
        <el-button type="primary" plain round size="small" @click="router.push('/blogEdit')">
          + 写探店笔记
        </el-button>
        <el-button round size="small" @click="router.push('/shopList')">全部商户</el-button>
      </div>
    </section>

    <el-skeleton v-if="loading" :rows="4" animated />
    <div v-else class="blog-grid">
      <article
        v-for="blog in blogs"
        :key="blog.id"
        class="blog-card sw-card"
        @click="router.push(`/blogDetail/${blog.id}`)"
      >
        <div class="blog-cover">
          <img :src="firstImage(blog.images)" :alt="blog.title" loading="lazy" />
        </div>
        <div class="blog-body">
          <h3 class="blog-title">{{ blog.title }}</h3>
          <div class="blog-footer">
            <div class="author" @click.stop="router.push(`/InfoOther/${blog.userId}`)">
              <el-avatar :size="24" :src="blog.icon">{{ (blog.name || 'W').slice(0, 1) }}</el-avatar>
              <span>{{ blog.name || 'SpotWave 探店官' }}</span>
            </div>
            <button class="like-btn" :class="{ liked: blog.isLike }" @click.stop="handleLike(blog)">
              ♥ {{ blog.liked || 0 }}
            </button>
          </div>
        </div>
      </article>
    </div>

    <div class="load-more">
      <el-button round :loading="loadingMore" @click="loadMoreBlogs">加载更多探店</el-button>
    </div>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { fetchShopTypes, fetchHotBlogs, fetchShopVouchers, toggleLikeBlog, recordDailyUv } from '@/api'
import { useUserStore } from '@/stores/user'

const router = useRouter()
const userStore = useUserStore()

const keyword = ref('')
const shopTypes = ref([])
const featuredVouchers = ref([])
const blogs = ref([])
const page = ref(1)
const loading = ref(true)
const loadingMore = ref(false)

function firstImage(images) {
  if (!images) return 'https://images.unsplash.com/photo-1555396273-367ea4eb4db5?w=600'
  return images.split(',')[0]
}

function goSearch() {
  router.push({ path: '/shopList', query: { name: keyword.value.trim() } })
}

async function handleLike(blog) {
  if (!userStore.isLoggedIn) {
    ElMessage.warning('请先登录后点赞')
    router.push('/login')
    return
  }
  try {
    const likedNow = await toggleLikeBlog(blog.id)
    blog.isLike = likedNow
    blog.liked = Math.max(0, (blog.liked || 0) + (likedNow ? 1 : -1))
  } catch {
    // Error toast handled by request interceptor
  }
}

async function loadMoreBlogs() {
  loadingMore.value = true
  const nextPage = page.value + 1
  try {
    const next = await fetchHotBlogs(nextPage)
    if (!next || next.length === 0) {
      ElMessage.info('没有更多热门探店笔记了')
    } else {
      page.value = nextPage
      blogs.value.push(...next)
    }
  } catch {
    // Keep current page intact so retry re-requests the same page
  } finally {
    loadingMore.value = false
  }
}

async function loadFeaturedSeckillVouchers() {
  const results = await Promise.allSettled([
    fetchShopVouchers(1),
    fetchShopVouchers(2),
    fetchShopVouchers(3)
  ])
  const collected = []
  for (const r of results) {
    if (r.status === 'fulfilled' && Array.isArray(r.value)) {
      collected.push(...r.value.filter((v) => v.type === 1))
    }
  }
  featuredVouchers.value = collected.slice(0, 6)
}

onMounted(async () => {
  try {
    recordDailyUv().catch(() => {})
    const [types, hot] = await Promise.all([
      fetchShopTypes(),
      fetchHotBlogs(1),
      loadFeaturedSeckillVouchers()
    ])
    shopTypes.value = types || []
    blogs.value = hot || []
  } finally {
    loading.value = false
  }
})
</script>

<style scoped>
.hero {
  padding: 28px;
  background: linear-gradient(125deg, #1b2235 0%, #2c1e28 60%, #4b231b 100%);
  color: #fff;
  margin-bottom: 24px;
}
.hero-tag {
  display: inline-block;
  padding: 4px 12px;
  border-radius: 999px;
  background: rgba(255, 90, 54, 0.22);
  color: #ff9c84;
  font-size: 12px;
  font-weight: 700;
}
.hero h1 {
  margin: 12px 0 8px;
  font-size: 28px;
  line-height: 1.3;
}
.hero p {
  margin: 0 0 18px;
  color: rgba(255, 255, 255, 0.78);
  font-size: 14px;
}
.hero-search {
  max-width: 560px;
}
.category-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(120px, 1fr));
  gap: 12px;
  margin-bottom: 28px;
}
.cat-tile {
  padding: 16px 12px;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 8px;
  cursor: pointer;
  transition: transform 0.18s ease, border-color 0.18s ease;
  font-size: 14px;
  font-weight: 600;
}
.cat-tile:hover {
  transform: translateY(-2px);
  border-color: var(--sw-primary);
}
.cat-icon {
  width: 42px;
  height: 42px;
  border-radius: 12px;
  background: var(--sw-primary-soft);
  color: var(--sw-primary);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 18px;
  font-weight: 800;
}
.section-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 16px;
}
.section-head h2 {
  margin: 0;
  font-size: 20px;
}
.section-actions {
  display: flex;
  gap: 10px;
}
.blog-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(260px, 1fr));
  gap: 18px;
}
.blog-card {
  overflow: hidden;
  cursor: pointer;
  transition: transform 0.18s ease;
}
.blog-card:hover {
  transform: translateY(-3px);
}
.blog-cover {
  height: 190px;
  overflow: hidden;
  background: #eee;
}
.blog-cover img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}
.blog-body {
  padding: 14px;
}
.blog-title {
  margin: 0 0 12px;
  font-size: 15px;
  line-height: 1.45;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.blog-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 13px;
  color: var(--sw-muted);
}
.author {
  display: flex;
  align-items: center;
  gap: 6px;
}
.like-btn {
  border: 1px solid var(--sw-border);
  background: #fff;
  color: var(--sw-muted);
  border-radius: 999px;
  padding: 4px 10px;
  cursor: pointer;
  font-size: 12px;
}
.like-btn.liked {
  border-color: var(--sw-primary);
  color: var(--sw-primary);
  background: var(--sw-primary-soft);
}
.load-more {
  margin-top: 24px;
  text-align: center;
}
.seckill-showcase {
  margin-bottom: 28px;
}
.seckill-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(280px, 1fr));
  gap: 14px;
}
.seckill-card {
  padding: 16px;
  border-left: 4px solid var(--sw-primary);
  cursor: pointer;
  display: flex;
  flex-direction: column;
  gap: 8px;
  transition: transform 0.18s ease, border-color 0.18s ease;
}
.seckill-card:hover {
  transform: translateY(-2px);
  border-color: var(--sw-primary);
}
.seckill-tags {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.seckill-stock {
  font-size: 12px;
  font-weight: 700;
  color: var(--sw-success);
}
.seckill-stock.soldout {
  color: #ef4444;
}
.seckill-title {
  margin: 0;
  font-size: 16px;
}
.seckill-sub {
  margin: 0;
  font-size: 12px;
  color: var(--sw-muted);
}
.seckill-bottom {
  margin-top: auto;
  padding-top: 8px;
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.seckill-prices {
  display: flex;
  align-items: baseline;
  gap: 6px;
}
.seckill-pay {
  font-size: 20px;
}
.seckill-orig {
  font-size: 12px;
  color: var(--sw-muted);
  text-decoration: line-through;
}
</style>
