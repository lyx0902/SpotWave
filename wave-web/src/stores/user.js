import { defineStore } from 'pinia'
import { ref, computed } from 'vue'

export const useUserStore = defineStore(
  'spotwave-user',
  () => {
    const token = ref('')
    const userInfo = ref(null)

    const isLoggedIn = computed(() => Boolean(token.value))
    const userId = computed(() => (userInfo.value?.id ? String(userInfo.value.id) : ''))
    const memberLevel = computed(() => Number(userInfo.value?.level ?? 0))

    function setAuth(newToken, user) {
      token.value = newToken || ''
      userInfo.value = user || null
    }

    function updateUser(patch) {
      if (!userInfo.value) {
        userInfo.value = { ...patch }
      } else {
        userInfo.value = { ...userInfo.value, ...patch }
      }
    }

    function clearAuth() {
      token.value = ''
      userInfo.value = null
    }

    return {
      token,
      userInfo,
      isLoggedIn,
      userId,
      memberLevel,
      setAuth,
      updateUser,
      clearAuth
    }
  },
  {
    persist: {
      key: 'spotwave-user',
      storage: localStorage
    }
  }
)
