import { createApp } from 'vue'
import { createPinia } from 'pinia'
import piniaPluginPersistedstate from 'pinia-plugin-persistedstate'
import ElementPlus from 'element-plus'
import 'element-plus/dist/index.css'
import * as ElementPlusIconsVue from '@element-plus/icons-vue'
import { useUserStore } from '@/stores/user'
import { fetchMe } from '@/api'
import App from './App.vue'
import router from './router'
import './styles/theme.css'

const app = createApp(App)
const pinia = createPinia()
pinia.use(piniaPluginPersistedstate)

for (const [key, component] of Object.entries(ElementPlusIconsVue)) {
  app.component(key, component)
}

app.use(pinia)
app.use(router)
app.use(ElementPlus)
const session = useUserStore()
const restoredToken = session.token
if (restoredToken) {
  fetchMe().then(user => {
    if (session.token !== restoredToken) return
    if (user?.id) session.setAuth(restoredToken, user)
    else session.clearAuth()
  }).catch(() => { /* 401 is handled centrally. Preserve sessions on network errors. */ })
}
app.mount('#app')
