import axios from 'axios'
import JSONbig from 'json-bigint'
import { ElMessage } from 'element-plus'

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
    const raw = localStorage.getItem('spotwave-user')
    if (raw) {
      try {
        const parsed = JSON.parse(raw)
        if (parsed?.token) {
          config.headers.authorization = parsed.token
        }
      } catch {
        // Ignore malformed local storage
      }
    }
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
        localStorage.removeItem('spotwave-user')
      }
      ElMessage.error(errMsg)
      return Promise.reject(new Error(errMsg))
    }
    return payload
  },
  (error) => {
    const status = error?.response?.status
    const msg = error?.response?.data?.message || error.message || '网络请求异常'
    if (status === 401) {
      localStorage.removeItem('spotwave-user')
      ElMessage.warning('请先登录 SpotWave 账号')
    } else {
      ElMessage.error(msg)
    }
    return Promise.reject(error)
  }
)

export default request
