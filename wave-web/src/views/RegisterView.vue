<template>
  <div class="auth-wrap">
    <div class="auth-card sw-card">
      <div class="auth-head">
        <h2>注册 SpotWave 新账号</h2>
        <p>创建您的本地生活档案，畅享会员等级权益与秒杀提醒</p>
      </div>

      <el-form :model="form" label-position="top">
        <el-form-item label="手机号">
          <el-input v-model="form.phone" placeholder="请输入11位手机号" maxlength="11" />
        </el-form-item>
        <el-form-item label="短信验证码">
          <div class="code-row">
            <el-input v-model="form.code" placeholder="请输入6位验证码" maxlength="6" />
            <el-button :disabled="countdown > 0 || sendingCode" :loading="sendingCode" @click="handleSendCode">
              {{ countdown > 0 ? `${countdown}s` : '获取验证码' }}
            </el-button>
          </div>
        </el-form-item>
        <el-form-item label="设置密码">
          <el-input v-model="form.password" type="password" show-password placeholder="至少6位字符" />
        </el-form-item>
        <el-form-item label="个性昵称">
          <el-input v-model="form.nickName" placeholder="选填，默认自动生成 wave_ 前缀昵称" />
        </el-form-item>
      </el-form>

      <el-button type="primary" size="large" class="submit-btn" :loading="submitting" @click="handleRegister">
        完成注册并登录
      </el-button>

      <div class="auth-footer">
        已有账号？
        <router-link to="/login" class="link">返回登录</router-link>
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, reactive, onUnmounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { sendSmsCode, registerUser } from '@/api'
import { useUserStore } from '@/stores/user'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const submitting = ref(false)
const sendingCode = ref(false)
const countdown = ref(0)
let countdownTimer = null
const form = reactive({
  phone: '',
  code: '',
  password: '',
  nickName: ''
})

function clearCountdownTimer() {
  if (countdownTimer) {
    clearInterval(countdownTimer)
    countdownTimer = null
  }
}

async function handleSendCode() {
  if (sendingCode.value || countdown.value > 0) return
  if (!/^1[3-9]\d{9}$/.test(form.phone)) {
    ElMessage.warning('请输入有效的11位手机号')
    return
  }
  sendingCode.value = true
  try {
    const code = await sendSmsCode(form.phone)
    form.code = code || ''
    ElMessage.success(`验证码已发送${code ? '（联调码：' + code + '）' : ''}`)
    clearCountdownTimer()
    countdown.value = 60
    countdownTimer = setInterval(() => {
      countdown.value -= 1
      if (countdown.value <= 0) clearCountdownTimer()
    }, 1000)
  } finally {
    sendingCode.value = false
  }
}

function resolveRedirectPath() {
  const target = typeof route.query.redirect === 'string' ? route.query.redirect : ''
  return target.startsWith('/') && !target.startsWith('//') ? target : '/index'
}

async function handleRegister() {
  if (!form.phone || !form.code || !form.password) {
    ElMessage.warning('请完整填写手机号、验证码和密码')
    return
  }
  submitting.value = true
  try {
    const res = await registerUser(form)
    userStore.setAuth(res.token, res.user)
    ElMessage.success('注册成功，已自动登录')
    router.replace(resolveRedirectPath())
  } finally {
    submitting.value = false
  }
}

onUnmounted(clearCountdownTimer)
</script>

<style scoped>
.auth-wrap {
  display: flex;
  justify-content: center;
  padding: 48px 16px;
}
.auth-card {
  width: 100%;
  max-width: 440px;
  padding: 32px;
}
.auth-head h2 {
  margin: 0 0 6px;
}
.auth-head p {
  margin: 0 0 20px;
  font-size: 13px;
  color: var(--sw-muted);
}
.code-row {
  display: flex;
  gap: 10px;
  width: 100%;
}
.submit-btn {
  width: 100%;
  margin-top: 8px;
}
.auth-footer {
  margin-top: 18px;
  text-align: center;
  font-size: 13px;
  color: var(--sw-muted);
}
.link {
  color: var(--sw-primary);
  font-weight: 600;
}
</style>
