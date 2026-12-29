<template>
  <div class="sw-container">
    <div class="sw-card edit-card">
      <h2>发布探店笔记</h2>
      <p class="hint">发布后将自动推送至所有关注您的粉丝 Feed 流中</p>

      <el-form :model="form" label-position="top">
        <el-form-item label="笔记标题">
          <el-input v-model="form.title" placeholder="一句话概括你的惊喜体验..." maxlength="100" show-word-limit />
        </el-form-item>

        <el-form-item label="关联本地商户">
          <el-select v-model="form.shopId" placeholder="请选择打卡商户" style="width: 100%" filterable>
            <el-option v-for="s in shops" :key="s.id" :label="`${s.name}（${s.area}）`" :value="s.id" />
          </el-select>
        </el-form-item>

        <el-form-item label="探店配图（支持本地上传或粘贴图片 URL）">
          <div class="img-tools">
            <el-upload :show-file-list="false" :http-request="handleUpload" accept="image/*">
              <el-button type="primary" plain>上传本地图片</el-button>
            </el-upload>
            <el-input v-model="imageUrlInput" placeholder="或输入图片URL后点击添加" style="flex: 1" />
            <el-button @click="addImageUrl">添加URL</el-button>
          </div>
          <div v-if="images.length > 0" class="preview-grid">
            <div v-for="(img, idx) in images" :key="idx" class="preview-item">
              <img :src="img" alt="preview" />
              <button type="button" class="remove-btn" @click.prevent="images.splice(idx, 1)">×</button>
            </div>
          </div>
        </el-form-item>

        <el-form-item label="探店体验正文">
          <el-input
            v-model="form.content"
            type="textarea"
            :rows="6"
            placeholder="分享环境、招牌菜品、优惠券核销体验或避坑建议..."
          />
        </el-form-item>

        <div class="form-actions">
          <el-button @click="router.back()">取消</el-button>
          <el-button type="primary" :loading="submitting" @click="handlePublish">发布笔记</el-button>
        </div>
      </el-form>
    </div>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { fetchShopsByType, uploadBlogImage, createBlog } from '@/api'
import { useUserStore } from '@/stores/user'

const router = useRouter()
const userStore = useUserStore()

const shops = ref([])
const images = ref([])
const imageUrlInput = ref('')
const submitting = ref(false)
const form = reactive({
  title: '',
  shopId: '',
  content: ''
})

async function handleUpload({ file }) {
  const url = await uploadBlogImage(file)
  if (url) {
    images.value.push(url)
    ElMessage.success('图片上传成功')
  }
}

function addImageUrl() {
  const url = imageUrlInput.value.trim()
  if (!url) return
  images.value.push(url)
  imageUrlInput.value = ''
}

async function handlePublish() {
  if (!userStore.isLoggedIn) {
    ElMessage.warning('请先登录后发布探店笔记')
    router.push('/login')
    return
  }
  if (!form.title.trim() || !form.shopId || !form.content.trim()) {
    ElMessage.warning('请填写标题、关联商户和正文内容')
    return
  }
  const finalImages = images.value.length > 0
    ? images.value.join(',')
    : 'https://images.unsplash.com/photo-1555396273-367ea4eb4db5?w=800'

  submitting.value = true
  try {
    const blogId = await createBlog({
      title: form.title.trim(),
      shopId: form.shopId,
      images: finalImages,
      content: form.content.trim()
    })
    ElMessage.success('探店笔记发布成功！')
    router.push(`/blogDetail/${blogId}`)
  } finally {
    submitting.value = false
  }
}

onMounted(async () => {
  shops.value = (await fetchShopsByType({ current: 1 })) || []
})
</script>

<style scoped>
.edit-card {
  max-width: 760px;
  margin: 0 auto;
  padding: 28px;
}
.edit-card h2 {
  margin: 0 0 6px;
}
.hint {
  margin: 0 0 22px;
  font-size: 13px;
  color: var(--sw-muted);
}
.img-tools {
  display: flex;
  gap: 10px;
  width: 100%;
  flex-wrap: wrap;
}
.preview-grid {
  margin-top: 12px;
  display: flex;
  gap: 10px;
  flex-wrap: wrap;
}
.preview-item {
  position: relative;
  width: 96px;
  height: 96px;
}
.preview-item img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  border-radius: 10px;
}
.remove-btn {
  position: absolute;
  top: -6px;
  right: -6px;
  width: 22px;
  height: 22px;
  border-radius: 50%;
  border: none;
  background: #141824;
  color: #fff;
  cursor: pointer;
}
.form-actions {
  display: flex;
  justify-content: flex-end;
  gap: 12px;
}
</style>
