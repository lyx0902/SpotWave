<template>
  <div class="sw-shell">
    <header class="sw-navbar">
      <div class="sw-nav-inner">
        <router-link to="/index" class="sw-brand">
          <span class="sw-logo-mark">SW</span>
          <span class="sw-brand-text">SpotWave</span>
        </router-link>

        <nav class="sw-nav-links">
          <router-link to="/index" active-class="active">发现首页</router-link>
          <router-link to="/shopList" active-class="active">本地好店</router-link>
          <router-link to="/blogEdit" active-class="active">发布探店</router-link>
          <router-link to="/InfoHtml" active-class="active">个人中心</router-link>
        </nav>

        <div class="sw-nav-actions">
          <template v-if="userStore.isLoggedIn">
            <router-link to="/InfoHtml" class="sw-user-pill">
              <el-avatar :size="28" :src="userStore.userInfo?.icon">
                {{ (userStore.userInfo?.nickName || 'W').slice(0, 1) }}
              </el-avatar>
              <span>{{ userStore.userInfo?.nickName || 'Wave用户' }}</span>
              <span class="sw-vip-badge">VIP{{ userStore.memberLevel }}</span>
            </router-link>
            <el-button size="small" plain @click="handleLogout">退出</el-button>
          </template>
          <template v-else>
            <el-button type="primary" size="small" round @click="router.push('/login')">登录 / 注册</el-button>
          </template>
        </div>
      </div>
    </header>

    <main class="sw-main">
      <router-view :key="userStore.userId + ':' + (['ShopList', 'ShopDetail'].includes($route.name) ? $route.fullPath : $route.name)" />
    </main>

    <AiAssistantWidget :key="userStore.userId || 'guest'" />
  </div>
</template>

<script setup>
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useUserStore } from '@/stores/user'
import { logoutUser } from '@/api'
import AiAssistantWidget from '@/components/AiAssistantWidget.vue'

const router = useRouter()
const userStore = useUserStore()

async function handleLogout() {
  try {
    await logoutUser()
  } catch {
    // Clear local session even if backend token already expired
  }
  userStore.clearAuth()
  ElMessage.success('已安全退出登录')
  router.push('/index')
}
</script>

<style scoped>
.sw-shell {
  min-height: 100vh;
  display: flex;
  flex-direction: column;
}
.sw-navbar {
  position: sticky;
  top: 0;
  z-index: 100;
  background: rgba(255, 255, 255, 0.92);
  backdrop-filter: blur(12px);
  border-bottom: 1px solid var(--sw-border);
}
.sw-nav-inner {
  max-width: 1120px;
  margin: 0 auto;
  padding: 12px 16px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
}
.sw-brand {
  display: flex;
  align-items: center;
  gap: 10px;
  font-weight: 800;
  font-size: 20px;
  letter-spacing: -0.02em;
}
.sw-logo-mark {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 34px;
  height: 34px;
  border-radius: 10px;
  background: linear-gradient(135deg, #ff5a36, #ff8f3f);
  color: #fff;
  font-size: 14px;
  font-weight: 800;
}
.sw-nav-links {
  display: flex;
  gap: 22px;
  font-size: 14px;
  font-weight: 600;
  color: var(--sw-muted);
}
.sw-nav-links a:hover,
.sw-nav-links a.active {
  color: var(--sw-primary);
}
.sw-nav-actions {
  display: flex;
  align-items: center;
  gap: 10px;
}
.sw-user-pill {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  font-size: 13px;
  font-weight: 600;
}
.sw-main {
  flex: 1;
}
</style>
