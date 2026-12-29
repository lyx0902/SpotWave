<template>
  <div class="sw-container">
    <div class="toolbar sw-card">
      <div class="toolbar-top">
        <h2>{{ pageTitle }}</h2>
        <el-input
          v-model="keyword"
          placeholder="搜索商圈、商户名称或菜品（ES 混合搜索）"
          clearable
          style="max-width: 300px"
          @keyup.enter="handleSearch"
          @clear="handleSearch"
        >
          <template #append>
            <el-button @click="handleSearch">搜索</el-button>
          </template>
        </el-input>
      </div>

      <div class="filter-bar">
        <el-radio-group v-model="sortBy" size="small" @change="reload">
          <el-radio-button value="sold">销量最高</el-radio-button>
          <el-radio-button value="score">评分优先</el-radio-button>
          <el-radio-button value="comments">评价最多</el-radio-button>
          <el-radio-button value="distance">附近距离 (GEO)</el-radio-button>
        </el-radio-group>

        <el-select
          v-model="selectedTypeId"
          placeholder="全部分类"
          clearable
          size="small"
          style="width: 160px"
          @change="changeCategory"
        >
          <el-option v-for="t in shopTypes" :key="t.id" :label="t.name" :value="String(t.id)" />
        </el-select>
      </div>
    </div>

    <el-skeleton v-if="loading" :rows="5" animated />
    <el-empty v-else-if="shops.length === 0" description="暂无匹配的商户" />
    <div v-else class="shop-list">
      <article
        v-for="shop in shops"
        :key="shop.id"
        class="shop-card sw-card"
        @click="router.push(`/shopDetail/${shop.id}`)"
      >
        <img class="shop-thumb" :src="firstImage(shop.images)" :alt="shop.name" />
        <div class="shop-info">
          <div class="shop-title-row">
            <h3>{{ shop.name }}</h3>
            <span v-if="shop.distanceKm != null || shop.distance != null" class="distance-pill">
              距您 {{ Number(shop.distanceKm ?? shop.distance).toFixed(2) }} km
            </span>
          </div>
          <div class="shop-meta">
            <span class="score">★ {{ ((shop.score || 45) / 10).toFixed(1) }}</span>
            <span>{{ shop.comments || 0 }} 条评价</span>
            <span>月销 {{ shop.sold || 0 }}</span>
            <span>人均 ¥{{ ((shop.avgPrice || 0) / 100).toFixed(0) }}</span>
          </div>
          <div class="shop-addr">{{ shop.area }} · {{ shop.address }}</div>
          <div class="shop-hours">营业时间：{{ shop.openHours || '10:00-22:00' }}</div>
        </div>
      </article>
    </div>

    <div v-if="!loading && (page > 1 || shops.length >= pageSize)" class="pager-bar">
      <el-button size="small" round :disabled="page <= 1" @click="goPage(page - 1)">上一页</el-button>
      <span class="pager-num">第 {{ page }} 页</span>
      <el-button size="small" round :disabled="shops.length < pageSize" @click="goPage(page + 1)">下一页</el-button>
    </div>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { fetchShopTypes, fetchShopsByType, hybridSearchShops } from '@/api'

const route = useRoute()
const router = useRouter()

const shopTypes = ref([])
const shops = ref([])
const loading = ref(true)
const page = ref(1)
const pageSize = 10
const selectedTypeId = ref(route.query.typeId ? String(route.query.typeId) : '')
const keyword = ref(route.query.name ? String(route.query.name) : '')
const sortBy = ref(['score', 'comments', 'distance'].includes(route.query.sortBy) ? route.query.sortBy : 'sold')

function changeCategory() {
  page.value = 1
  const type = shopTypes.value.find(t => String(t.id) === selectedTypeId.value)
  return router.replace({
    path: route.path,
    query: {
      name: keyword.value.trim() || undefined,
      typeId: selectedTypeId.value || undefined,
      typeName: type?.name,
      sortBy: sortBy.value === 'sold' ? undefined : sortBy.value
    }
  })
}

function handleSearch() {
  page.value = 1
  reload()
}

function goPage(nextPage) {
  if (nextPage < 1) return
  page.value = nextPage
  reload()
}

const pageTitle = computed(() => {
  if (keyword.value) return `搜索“${keyword.value}”`
  const type = shopTypes.value.find(t => String(t.id) === selectedTypeId.value)
  return type?.name || '发现本地人气好店'
})

function firstImage(images) {
  if (!images) return 'https://images.unsplash.com/photo-1555396273-367ea4eb4db5?w=600'
  return images.split(',')[0]
}

async function reload() {
  loading.value = true
  try {
    if (keyword.value.trim()) {
      shops.value = (await hybridSearchShops({
        keyword: keyword.value.trim(),
        typeId: selectedTypeId.value ? Number(selectedTypeId.value) : null,
        x: 121.4737,
        y: 31.2304,
        pageNum: page.value,
        pageSize
      })) || []
    } else {
      const params = {
        typeId: selectedTypeId.value || undefined,
        current: page.value,
        sortBy: sortBy.value
      }
      if (sortBy.value === 'distance') {
        params.x = 121.4737
        params.y = 31.2304
      }
      shops.value = (await fetchShopsByType(params)) || []
    }
  } finally {
    loading.value = false
  }
}

onMounted(async () => {
  shopTypes.value = (await fetchShopTypes()) || []
  await reload()
})
</script>

<style scoped>
.toolbar {
  padding: 18px 20px;
  margin-bottom: 18px;
}
.toolbar-top {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}
.toolbar-top h2 {
  margin: 0;
  font-size: 20px;
}
.filter-bar {
  margin-top: 14px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}
.shop-list {
  display: flex;
  flex-direction: column;
  gap: 14px;
}
.shop-card {
  display: flex;
  gap: 16px;
  padding: 16px;
  cursor: pointer;
  transition: border-color 0.18s ease, transform 0.18s ease;
}
.shop-card:hover {
  border-color: var(--sw-primary);
  transform: translateY(-2px);
}
.shop-thumb {
  width: 136px;
  height: 112px;
  border-radius: 10px;
  object-fit: cover;
  flex-shrink: 0;
}
.shop-info {
  flex: 1;
  min-width: 0;
}
.shop-title-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}
.shop-title-row h3 {
  margin: 0;
  font-size: 17px;
}
.distance-pill {
  font-size: 12px;
  color: var(--sw-primary);
  background: var(--sw-primary-soft);
  padding: 2px 8px;
  border-radius: 999px;
  font-weight: 600;
}
.shop-meta {
  margin: 8px 0;
  display: flex;
  gap: 14px;
  flex-wrap: wrap;
  font-size: 13px;
  color: var(--sw-muted);
}
.score {
  color: #f59e0b;
  font-weight: 700;
}
.shop-addr, .shop-hours {
  font-size: 13px;
  color: var(--sw-muted);
  margin-top: 4px;
}
.pager-bar {
  margin-top: 18px;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 14px;
}
.pager-num {
  font-size: 13px;
  color: var(--sw-muted);
}
</style>
