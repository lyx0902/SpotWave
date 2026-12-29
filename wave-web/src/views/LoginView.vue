<template>
  <div class="auth-wrap">
    <div class="auth-card sw-card">
      <div class="auth-head">
        <h2>登录 SpotWave</h2>
        <p>登录解锁限时秒杀、每日签到与探店互动</p>
      </div>

      <el-tabs v-model="mode" stretch>
        <el-tab-pane label="短信验证码登录" name="sms">
          <el-form :model="form" label-position="top">
            <el-form-item label="手机号">
              <el-input v-model="form.phone" placeholder="请输入11位手机号（测试号：13800138000）" maxlength="11" />
            </el-form-item>
            <el-form-item label="短信验证码">
              <div class="code-row">
                <el-input v-model="form.code" placeholder="请输入6位验证码" maxlength="6" />
                <el-button :disabled="countdown > 0 || sendingCode" :loading="sendingCode" @click="handleSendCode">
                  {{ countdown > 0 ? `${countdown}s后重发` : '获取验证码' }}
                </el-button>
              </div>
            </el-form-item>
          </el-form>
        </el-tab-pane>

        <el-tab-pane label="密码登录" name="password">
          <el-form :model="form" label-position="top">
            <el-form-item label="手机号">
              <el-input v-model="form.phone" placeholder="请输入手机号（测试号：13800138000）" maxlength="11" />
            </el-form-item>
            <el-form-item label="密码">
              <el-input v-model="form.password" type="password" show-password placeholder="测试密码：123456" />
            </el-form-item>
          </el-form>
        </el-tab-pane>
      </el-tabs>

      <el-button type="primary" size="large" class="submit-btn" :loading="submitting" @click="handleLogin">
        立即登录
      </el-button>

      <div class="auth-footer">
        还没有账号？
        <router-link to="/register" class="link">立即注册新账号</router-link>
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, reactive, onUnmounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { sendSmsCode, loginUser } from '@/api'
import { useUserStore } from '@/stores/user'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const mode = ref('sms')
const submitting = ref(false)
const sendingCode = ref(false)
const countdown = ref(0)
let countdownTimer = null
const form = reactive({
  phone: '13800138000',
  code: '',
  password: ''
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

async function handleLogin() {
  if (!form.phone) {
    ElMessage.warning('请输入手机号')
    return
  }
  submitting.value = true
  try {
    const payload = mode.value === 'sms'
      ? { phone: form.phone, code: form.code }
      : { phone: form.phone, password: form.password }
    const res = await loginUser(payload)
    userStore.setAuth(res.token, res.user)
    ElMessage.success(`欢迎回来，${res.user?.nickName || 'SpotWave用户'}`)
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
