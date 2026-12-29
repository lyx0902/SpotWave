import request from '@/utils/request'

// ---- Auth & User ----
export const sendSmsCode = (phone) => request.post('/user/code', null, { params: { phone } })
export const loginUser = (data) => request.post('/user/login', data)
export const registerUser = (data) => request.post('/user/register', data)
export const logoutUser = () => request.post('/user/logout', null, { silentAuth: true, silentError: true })
export const fetchMe = () => request.get('/user/me', { silentAuth: true, silentError: true })
export const fetchMyProfile = () => request.get('/user/profile')
export const fetchUserProfile = (id) => request.get(`/user/${id}`)
export const updateUserProfile = (data) => request.put('/user/info', data)
export const dailySignIn = () => request.post('/user/sign')
export const fetchSignCount = () => request.get('/user/sign/count')
export const recordDailyUv = () => request.post('/user/uv')
export const fetchDailyUv = () => request.get('/user/uv')

// ---- Shop & Categories ----
export const fetchShopTypes = () => request.get('/shop-type/list')
export const fetchShopsByType = (params) => request.get('/shop/of/type', { params })
export const searchShopsByName = (params) => request.get('/shop/of/name', { params })
export const fetchShopDetail = (id) => request.get(`/shop/${id}`)

// ---- Voucher, Seckill, Subscription & Top Buyers ----
export const fetchShopVouchers = (shopId) => request.get(`/voucher/list/${shopId}`)
export const fetchVoucherDetail = (voucherId) => request.get(`/voucher/detail/${voucherId}`)
export const acquireSeckillToken = (voucherId) => request.post(`/voucher-order/token/${voucherId}`)
export const submitSeckillOrder = (data) => request.post('/voucher-order/seckill', data)
export const pollSeckillOrderResult = (orderId) =>
  request.get(`/voucher-order/result/${orderId}`, { silentError: true })
export const fetchMyOrders = (status) => request.get('/voucher-order/my', { params: status ? { status } : {} })
export const fetchOrderById = (orderId) => request.get(`/voucher-order/${orderId}`)
export const fetchOrderRouter = (orderId) => request.get(`/voucher-order/router/${orderId}`)
export const cancelVoucherOrder = (data) => request.post('/voucher-order/cancel', data)
export const simulatePayOrder = (orderId, payType = 1) =>
  request.post(`/voucher-order/pay/simulate/${orderId}`, null, { params: { payType } })
export const refundVoucherOrder = (orderId, reason) =>
  request.post(`/voucher-order/refund/${orderId}`, null, { params: { reason } })
export const subscribeVoucherRestock = (data) => request.post('/voucher/subscribe', data)
export const unsubscribeVoucherRestock = (voucherId) => request.delete(`/voucher/subscribe/${voucherId}`)
export const fetchSubscribeStatus = (voucherId) => request.get(`/voucher/subscribe/status/${voucherId}`)
export const fetchMySubscriptions = () => request.get('/voucher/subscribe/my')
export const fetchShopTopBuyers = (shopId, topN = 10) =>
  request.get(`/voucher/top-buyers/${shopId}`, { params: { topN } })

// ---- Discovery Blogs, Comments, Follows & Upload ----
export const fetchHotBlogs = (current = 1) => request.get('/blog/hot', { params: { current } })
export const fetchBlogDetail = (id) => request.get(`/blog/${id}`)
export const fetchMyBlogs = (current = 1) => request.get('/blog/of/me', { params: { current } })
export const fetchUserBlogs = (id, current = 1) => request.get('/blog/of/user', { params: { id, current } })
export const createBlog = (data) => request.post('/blog', data)
export const toggleLikeBlog = (id) => request.put(`/blog/like/${id}`)
export const fetchBlogTopLikes = (id, topN = 5) => request.get(`/blog/likes/${id}`, { params: { topN } })
export const fetchFollowFeed = (lastId, offset = 0) =>
  request.get('/blog/of/follow', { params: { lastId, offset } })
export const fetchBlogComments = (blogId) => request.get(`/blog-comments/list/${blogId}`)
export const postBlogComment = (data) => request.post('/blog-comments', data)
export const toggleFollowUser = (id, isFollow) => request.put(`/follow/${id}/${isFollow}`)
export const checkIsFollow = (id) => request.get(`/follow/or/not/${id}`)
export const fetchCommonFollows = (id) => request.get(`/follow/common/${id}`)
export const uploadBlogImage = (file) => {
  const formData = new FormData()
  formData.append('file', file)
  return request.post('/upload/blog', formData, {
    headers: { 'Content-Type': 'multipart/form-data' }
  })
}

// ---- Hybrid Search (U5) & AI Assistant (U6) ----
export const hybridSearchShops = (data) => request.post('/search/shops', data)
export const hybridSearchBlogs = (data) => request.post('/search/blogs', data)
export const sendAiChat = (data) => request.post('/ai/chat', data, { timeout: 65000 })
export const fetchAiHistory = (sessionId) =>
  request.get(`/ai/history/${sessionId}`, { silentAuth: true, silentError: true })
export const clearAiHistory = (sessionId) =>
  request.delete(`/ai/history/${sessionId}`, { silentAuth: true, silentError: true })
