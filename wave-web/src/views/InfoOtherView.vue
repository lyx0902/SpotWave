<template>
  <div class="sw-container">
    <el-skeleton v-if="loading" :rows="5" animated />
    <template v-else-if="targetUser">
      <section class="sw-card other-banner">
        <div class="other-left">
          <el-avatar :size="68" :src="targetUser.icon">
            {{ (targetUser.nickName || 'W').slice(0, 1) }}
          </el-avatar>
          <div>
            <div class="name-row">
              <h1>{{ targetUser.nickName }}</h1>
              <span class="sw-vip-badge">VIP{{ targetUser.level || 0 }}</span>
            </div>
            <p class="bio">{{ targetUser.introduce || 'SpotWave 社区探店达人' }}</p>
            <div class="meta">
              <span>城市：{{ targetUser.city || '未知' }}</span>
              <span>关注 {{ targetUser.followee || 0 }}</span>
              <span>粉丝 {{ targetUser.fans || 0 }}</span>
            </div>
          </div>
        </div>

        <el-button
          v-if="userStore.userId !== String(targetUser.id)"
          :type="followed ? 'default' : 'primary'"
          round
          @click="handleToggleFollow"
        >
          {{ followed ? '已关注' : '+ 关注' }}
        </el-button>
      </section>

      <section class="sw-card tabs-panel">
        <el-tabs v-model="activeTab">
          <el-tab-pane :label="`TA 的探店笔记 (${blogs.length})`" name="blogs">
            <el-empty v-if="blogs.length === 0" description="该用户暂未发布探店笔记" />
            <div v-else class="blog-grid">
              <div
                v-for="b in blogs"
                :key="b.id"
                class="blog-tile"
                @click="router.push(`/blogDetail/${b.id}`)"
              >
                <img :src="firstImage(b.images)" :alt="b.title" />
                <div class="tile-title">{{ b.title }}</div>
                <div class="tile-meta">♥ {{ b.liked || 0 }}</div>
              </div>
            </div>
          </el-tab-pane>

          <el-tab-pane :label="`共同关注 (${commonFollows.length})`" name="common">
            <el-empty v-if="!userStore.isLoggedIn" description="登录后可查看共同关注" />
            <el-empty v-else-if="commonFollows.length === 0" description="暂无共同关注的好友" />
            <div v-else class="common-list">
              <div
                v-for="u in commonFollows"
                :key="u.id"
                class="common-card"
                @click="router.push(`/InfoOther/${u.id}`)"
              >
                <el-avatar :size="40" :src="u.icon">{{ (u.nickName || 'W').slice(0, 1) }}</el-avatar>
                <div>
                  <div class="common-name">{{ u.nickName }}</div>
                  <span class="sw-vip-badge">VIP{{ u.level || 0 }}</span>
                </div>
              </div>
            </div>
          </el-tab-pane>
        </el-tabs>
      </section>
    </template>
  </div>
</template>

<script setup>
import { ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import {
  fetchUserProfile,
  fetchUserBlogs,
  checkIsFollow,
  toggleFollowUser,
  fetchCommonFollows
} from '@/api'
import { useUserStore } from '@/stores/user'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const loading = ref(true)
const activeTab = ref('blogs')
const targetUser = ref(null)
const blogs = ref([])
const commonFollows = ref([])
const followed = ref(false)

function firstImage(images) {
  if (!images) return 'https://images.unsplash.com/photo-1555396273-367ea4eb4db5?w=600'
  return images.split(',')[0]
}

async function loadTarget(id) {
  const targetId = String(id || '1000')
  loading.value = true
  targetUser.value = null
  blogs.value = []
  commonFollows.value = []
  followed.value = false
  try {
    const [prof, userBlogs] = await Promise.all([
      fetchUserProfile(targetId),
      fetchUserBlogs(targetId, 1)
    ])
    if (String(route.params.id || route.query.id || '1000') !== targetId) return
    targetUser.value = prof
    blogs.value = userBlogs || []
    if (userStore.isLoggedIn && userStore.userId !== targetId) {
      const [isF, commons] = await Promise.all([
        checkIsFollow(targetId),
        fetchCommonFollows(targetId)
      ])
      if (String(route.params.id || route.query.id || '1000') !== targetId) return
      followed.value = Boolean(isF)
      commonFollows.value = commons || []
    }
  } finally {
    if (String(route.params.id || route.query.id || '1000') === targetId) {
      loading.value = false
    }
  }
}

async function handleToggleFollow() {
  if (!userStore.isLoggedIn) {
    ElMessage.warning('请先登录后关注')
    router.push('/login')
    return
  }
  const next = !followed.value
  await toggleFollowUser(targetUser.value.id, next)
  followed.value = next
  targetUser.value.fans = Math.max(0, (targetUser.value.fans || 0) + (next ? 1 : -1))
  ElMessage.success(next ? '已关注该用户' : '已取消关注')
}

watch(
  () => route.params.id || route.query.id,
  (newId) => {
    loadTarget(newId)
  },
  { immediate: true }
)
</script>

<style scoped>
.other-banner {
  padding: 24px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 16px;
  flex-wrap: wrap;
  margin-bottom: 20px;
}
.other-left {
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
.bio, .meta {
  margin: 6px 0 0;
  font-size: 13px;
  color: var(--sw-muted);
  display: flex;
  gap: 14px;
}
.tabs-panel {
  padding: 20px;
}
.blog-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(220px, 1fr));
  gap: 14px;
}
.blog-tile {
  border: 1px solid var(--sw-border);
  border-radius: 12px;
  overflow: hidden;
  cursor: pointer;
}
.blog-tile img {
  width: 100%;
  height: 150px;
  object-fit: cover;
}
.tile-title {
  padding: 10px 12px 4px;
  font-weight: 600;
  font-size: 14px;
}
.tile-meta {
  padding: 0 12px 12px;
  font-size: 12px;
  color: var(--sw-muted);
}
.common-list {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(200px, 1fr));
  gap: 12px;
}
.common-card {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 12px;
  border: 1px solid var(--sw-border);
  border-radius: 12px;
  cursor: pointer;
}
.common-name {
  font-weight: 600;
  font-size: 14px;
  margin-bottom: 4px;
}
</style>
