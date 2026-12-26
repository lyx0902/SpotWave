<template>
  <div class="sw-container">
    <div class="sw-card edit-profile-card">
      <h2>编辑个人资料</h2>
      <p class="hint">修改后的昵称与头像将实时同步至登录会话缓存</p>

      <el-form :model="form" label-position="top">
        <el-form-item label="用户昵称">
          <el-input v-model="form.nickName" placeholder="请输入昵称" maxlength="32" />
        </el-form-item>
        <el-form-item label="头像链接">
          <div class="avatar-row">
            <el-avatar :size="48" :src="form.icon">{{ (form.nickName || 'W').slice(0, 1) }}</el-avatar>
            <el-input v-model="form.icon" placeholder="输入头像 URL" />
          </div>
        </el-form-item>
        <el-form-item label="所在城市">
          <el-input v-model="form.city" placeholder="例如：上海 / 杭州 / 深圳" />
        </el-form-item>
        <el-form-item label="性别">
          <el-radio-group v-model="form.gender">
            <el-radio :value="false">男</el-radio>
            <el-radio :value="true">女</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="生日">
          <el-date-picker
            v-model="form.birthday"
            type="date"
            value-format="YYYY-MM-DD"
            placeholder="选择生日日期"
            style="width: 100%"
          />
        </el-form-item>
        <el-form-item label="个人简介">
          <el-input v-model="form.introduce" type="textarea" :rows="3" maxlength="200" show-word-limit />
        </el-form-item>

        <div class="actions">
          <el-button @click="router.push('/InfoHtml')">返回个人中心</el-button>
          <el-button type="primary" :loading="saving" @click="handleSave">保存修改</el-button>
        </div>
      </el-form>
    </div>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { fetchMyProfile, updateUserProfile } from '@/api'
import { useUserStore } from '@/stores/user'

const router = useRouter()
const userStore = useUserStore()
const saving = ref(false)

const form = reactive({
  nickName: '',
  icon: '',
  city: '',
  gender: false,
  birthday: '',
  introduce: ''
})

async function handleSave() {
  saving.value = true
  try {
    const updated = await updateUserProfile(form)
    if (updated) {
      userStore.updateUser({ nickName: updated.nickName, icon: updated.icon, level: updated.level })
    }
    ElMessage.success('个人资料已更新')
    router.push('/InfoHtml')
  } finally {
    saving.value = false
  }
}

onMounted(async () => {
  if (!userStore.isLoggedIn) {
    router.push('/login')
    return
  }
  const prof = await fetchMyProfile()
  if (prof) {
    form.nickName = prof.nickName || ''
    form.icon = prof.icon || ''
    form.city = prof.city || ''
    form.gender = Boolean(prof.gender)
    form.birthday = prof.birthday || ''
    form.introduce = prof.introduce || ''
  }
})
</script>

<style scoped>
.edit-profile-card {
  max-width: 620px;
  margin: 0 auto;
  padding: 28px;
}
.edit-profile-card h2 {
  margin: 0 0 6px;
}
.hint {
  margin: 0 0 20px;
  font-size: 13px;
  color: var(--sw-muted);
}
.avatar-row {
  display: flex;
  align-items: center;
  gap: 12px;
  width: 100%;
}
.actions {
  display: flex;
  justify-content: flex-end;
  gap: 12px;
}
</style>
