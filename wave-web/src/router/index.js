import { createRouter, createWebHistory } from 'vue-router'

const routes = [
  { path: '/', redirect: '/index' },
  { path: '/index', name: 'Index', component: () => import('@/views/IndexView.vue') },
  { path: '/login', name: 'Login', component: () => import('@/views/LoginView.vue') },
  { path: '/register', name: 'Register', component: () => import('@/views/RegisterView.vue') },
  { path: '/shopList', name: 'ShopList', component: () => import('@/views/ShopListView.vue') },
  { path: '/shopDetail/:id?', name: 'ShopDetail', component: () => import('@/views/ShopDetailView.vue') },
  { path: '/blogDetail/:id?', name: 'BlogDetail', component: () => import('@/views/BlogDetailView.vue') },
  { path: '/blogEdit', name: 'BlogEdit', component: () => import('@/views/BlogEditView.vue') },
  { path: '/InfoHtml', name: 'InfoHtml', component: () => import('@/views/InfoView.vue') },
  { path: '/InfoEdit', name: 'InfoEdit', component: () => import('@/views/InfoEditView.vue') },
  { path: '/InfoOther/:id?', name: 'InfoOther', component: () => import('@/views/InfoOtherView.vue') }
]

const router = createRouter({
  history: createWebHistory(),
  routes,
  scrollBehavior() {
    return { top: 0 }
  }
})

export default router
