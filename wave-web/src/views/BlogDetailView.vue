<template>
  <div class="sw-container">
    <el-skeleton v-if="loading" :rows="6" animated />
    <template v-else-if="blog">
      <article class="sw-card blog-article">
        <div class="author-bar">
          <div class="author-left" @click="router.push(`/InfoOther/${blog.userId}`)">
            <el-avatar :size="44" :src="blog.icon">{{ (blog.name || 'W').slice(0, 1) }}</el-avatar>
            <div>
              <div class="author-name">{{ blog.name || 'SpotWave 探店官' }}</div>
              <div class="post-time">{{ blog.createTime }}</div>
            </div>
          </div>
          <el-button
            v-if="userStore.userId !== String(blog.userId)"
            :type="followed ? 'default' : 'primary'"
            round
            size="small"
            @click="handleToggleFollow"
          >
            {{ followed ? '已关注' : '+ 关注作者' }}
          </el-button>
        </div>

        <div class="gallery">
          <img v-for="(img, idx) in imageList" :key="idx" :src="img" :alt="blog.title" />
        </div>

        <h1 class="article-title">{{ blog.title }}</h1>
        <p class="article-content">{{ blog.content }}</p>

        <div v-if="shop" class="linked-shop" @click="router.push(`/shopDetail/${shop.id}`)">
          <img :src="firstImage(shop.images)" :alt="shop.name" />
          <div class="linked-info">
            <div class="linked-name">{{ shop.name }}</div>
            <div class="linked-sub">★ {{ ((shop.score || 45) / 10).toFixed(1) }} · {{ shop.area }} · 点击抢购专属优惠券</div>
          </div>
          <el-button type="primary" plain size="small" round>进店领券</el-button>
        </div>

        <div class="like-strip">
          <el-button :type="blog.isLike ? 'primary' : 'default'" round @click="handleLike">
            ♥ {{ blog.isLike ? '已赞' : '点赞' }} ({{ blog.liked || 0 }})
          </el-button>
          <div class="top-likes">
            <span class="top-label">最早点赞 Top 榜：</span>
            <el-avatar
              v-for="u in topLikers"
              :key="u.id"
              :size="28"
              :src="u.icon"
              :title="u.nickName"
              class="liker-avatar"
              @click="router.push(`/InfoOther/${u.id}`)"
            >
              {{ (u.nickName || 'W').slice(0, 1) }}
            </el-avatar>
            <span v-if="topLikers.length === 0" class="empty-likes">快来抢占沙发赞</span>
          </div>
        </div>
      </article>

      <section class="sw-card comment-section">
        <h3>探店评论 ({{ comments.length }})</h3>
        <div class="comment-editor">
          <el-input
            v-model="commentText"
            type="textarea"
            :rows="2"
            placeholder="分享你的探店感受或向博主提问..."
          />
          <el-button type="primary" :loading="postingComment" @click="handlePostComment">发表评论</el-button>
        </div>

        <el-empty v-if="comments.length === 0" :image-size="60" description="暂无评论，发表第一条评价吧" />
        <ul v-else class="comment-list">
          <li v-for="c in comments" :key="c.id" class="comment-item">
            <el-avatar :size="34" :src="c.icon">{{ (c.nickName || 'W').slice(0, 1) }}</el-avatar>
            <div class="comment-body">
              <div class="comment-head">
                <span class="comment-author">{{ c.nickName || 'Wave用户' }}</span>
                <span class="comment-time">{{ c.createTime }}</span>
              </div>
              <p class="comment-text">{{ c.content }}</p>
            </div>
          </li>
        </ul>
      </section>
    </template>
  </div>
</template>

<script setup>
import { ref, computed, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import {
  fetchBlogDetail,
  fetchBlogTopLikes,
  fetchBlogComments,
  postBlogComment,
  toggleLikeBlog,
  fetchShopDetail,
  checkIsFollow,
  toggleFollowUser
} from '@/api'
import { useUserStore } from '@/stores/user'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const blogId = computed(() => String(route.params.id || route.query.id || '1'))
const loading = ref(true)
const blog = ref(null)
const shop = ref(null)
const topLikers = ref([])
const comments = ref([])
const followed = ref(false)
const commentText = ref('')
const postingComment = ref(false)

const imageList = computed(() => {
  if (!blog.value?.images) return []
  return blog.value.images.split(',').filter(Boolean)
})

function firstImage(images) {
  if (!images) return 'https://images.unsplash.com/photo-1555396273-367ea4eb4db5?w=600'
  return images.split(',')[0]
}

async function handleLike() {
  if (!userStore.isLoggedIn) {
    ElMessage.warning('请先登录后点赞')
    router.push('/login')
    return
  }
  const currentId = blogId.value
  const likedNow = await toggleLikeBlog(currentId)
  if (blog.value && blogId.value === currentId) {
    blog.value.isLike = likedNow
    blog.value.liked = Math.max(0, (blog.value.liked || 0) + (likedNow ? 1 : -1))
    topLikers.value = (await fetchBlogTopLikes(currentId, 5)) || []
  }
}

async function handleToggleFollow() {
  if (!userStore.isLoggedIn) {
    ElMessage.warning('请先登录后关注作者')
    router.push('/login')
    return
  }
  const next = !followed.value
  await toggleFollowUser(blog.value.userId, next)
  followed.value = next
  ElMessage.success(next ? '已关注该博主' : '已取消关注')
}

async function handlePostComment() {
  if (!userStore.isLoggedIn) {
    ElMessage.warning('请先登录后评论')
    router.push('/login')
    return
  }
  if (!commentText.value.trim()) {
    ElMessage.warning('评论内容不能为空')
    return
  }
  postingComment.value = true
  try {
    const created = await postBlogComment({ blogId: blogId.value, content: commentText.value.trim() })
    comments.value.unshift(created)
    commentText.value = ''
    ElMessage.success('评论发布成功')
  } finally {
    postingComment.value = false
  }
}

async function loadBlog(targetId) {
  loading.value = true
  blog.value = null
  shop.value = null
  topLikers.value = []
  comments.value = []
  followed.value = false
  commentText.value = ''
  try {
    const [b, likes, cmts] = await Promise.all([
      fetchBlogDetail(targetId),
      fetchBlogTopLikes(targetId, 5),
      fetchBlogComments(targetId)
    ])
    if (blogId.value !== targetId) return
    blog.value = b
    topLikers.value = likes || []
    comments.value = cmts || []
    if (b?.shopId) {
      fetchShopDetail(b.shopId).then((s) => {
        if (blogId.value === targetId) shop.value = s
      }).catch(() => {})
    }
    if (userStore.isLoggedIn && b?.userId && userStore.userId !== String(b.userId)) {
      checkIsFollow(b.userId).then((r) => {
        if (blogId.value === targetId) followed.value = Boolean(r)
      }).catch(() => {})
    }
  } finally {
    if (blogId.value === targetId) {
      loading.value = false
    }
  }
}

watch(blogId, (newId) => {
  loadBlog(newId)
}, { immediate: true })
</script>

<style scoped>
.blog-article {
  padding: 24px;
  margin-bottom: 20px;
}
.author-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 18px;
}
.author-left {
  display: flex;
  align-items: center;
  gap: 12px;
  cursor: pointer;
}
.author-name {
  font-weight: 700;
  font-size: 15px;
}
.post-time {
  font-size: 12px;
  color: var(--sw-muted);
}
.gallery {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(240px, 1fr));
  gap: 12px;
  margin-bottom: 18px;
}
.gallery img {
  width: 100%;
  max-height: 360px;
  object-fit: cover;
  border-radius: 12px;
}
.article-title {
  margin: 0 0 12px;
  font-size: 22px;
}
.article-content {
  margin: 0 0 20px;
  line-height: 1.75;
  color: #2b3242;
  white-space: pre-wrap;
}
.linked-shop {
  display: flex;
  align-items: center;
  gap: 14px;
  padding: 12px 16px;
  border-radius: 12px;
  background: var(--sw-bg);
  border: 1px solid var(--sw-border);
  cursor: pointer;
  margin-bottom: 18px;
}
.linked-shop img {
  width: 56px;
  height: 56px;
  border-radius: 10px;
  object-fit: cover;
}
.linked-info {
  flex: 1;
}
.linked-name {
  font-weight: 700;
}
.linked-sub {
  font-size: 12px;
  color: var(--sw-muted);
  margin-top: 4px;
}
.like-strip {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  flex-wrap: wrap;
  padding-top: 14px;
  border-top: 1px solid var(--sw-border);
}
.top-likes {
  display: flex;
  align-items: center;
  gap: 6px;
}
.top-label, .empty-likes {
  font-size: 13px;
  color: var(--sw-muted);
}
.liker-avatar {
  cursor: pointer;
}
.comment-section {
  padding: 22px;
}
.comment-section h3 {
  margin: 0 0 14px;
}
.comment-editor {
  display: flex;
  gap: 12px;
  align-items: flex-end;
  margin-bottom: 20px;
}
.comment-list {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 14px;
}
.comment-item {
  display: flex;
  gap: 12px;
  padding-bottom: 12px;
  border-bottom: 1px solid var(--sw-border);
}
.comment-body {
  flex: 1;
}
.comment-head {
  display: flex;
  justify-content: space-between;
  font-size: 13px;
}
.comment-author {
  font-weight: 600;
}
.comment-time {
  color: var(--sw-muted);
  font-size: 12px;
}
.comment-text {
  margin: 6px 0 0;
  font-size: 14px;
  line-height: 1.6;
}
</style>
