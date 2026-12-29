import { useUserStore } from '@/stores/user'
import axios from 'axios'
import JSONbig from 'json-bigint'
import { ElMessage } from 'element-plus'

function expireSession(config) {
  const store = useUserStore()
  if (config?.headers?.authorization === store.token) store.clearAuth()
}

const JSONbigString = JSONbig({ storeAsString: true })

const request = axios.create({
  baseURL: import.meta.env.VITE_API_BASE || '/api',
  timeout: 12000,
  transformResponse: [
    (data) => {
      if (typeof data !== 'string' || !data.trim()) {
        return data
      }
      try {
        return JSONbigString.parse(data)
      } catch {
        return data
      }
    }
  ]
})

request.interceptors.request.use(
  (config) => {
    const token = useUserStore().token
    if (token) config.headers.authorization = token
    return config
  },
  (error) => Promise.reject(error)
)

request.interceptors.response.use(
  (response) => {
    const payload = response.data
    if (payload && typeof payload === 'object' && 'success' in payload) {
      if (payload.success) {
        return payload.data
      }
      const errMsg = payload.message || '请求失败'
      if (payload.code === 401) {
        expireSession(response.config)
      }
      if (!response.config?.silentError && !(payload.code === 401 && response.config?.silentAuth)) {
        ElMessage.error(errMsg)
      }
      return Promise.reject(new Error(errMsg))
    }
    return payload
  },
  (error) => {
    const status = error?.response?.status
    const cfg = error?.config || {}
    const msg = error?.response?.data?.message || error.message || '网络请求异常'
    if (status === 401) {
      expireSession(cfg)
      if (!cfg.silentAuth && !cfg.silentError) {
        ElMessage.warning('请先登录 SpotWave 账号')
      }
    } else if (!cfg.silentError) {
      ElMessage.error(msg)
    }
    return Promise.reject(error)
  }
)

export default request
