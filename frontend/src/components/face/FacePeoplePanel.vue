<template>
  <section class="face-people">
    <div class="face-status-tabs" role="tablist" aria-label="人脸绑定状态">
      <button v-for="tab in tabs" :key="tab.value" type="button" role="tab" :aria-selected="filters.state === tab.value" @click="filters.state = tab.value"><span>{{ tab.label }}</span><Transition name="face-count" mode="out-in"><small :key="result.summary?.[tab.key]">{{ result.summary?.[tab.key] ?? '—' }}</small></Transition></button>
      <span class="face-tab-indicator" :style="{ transform: `translateX(${Math.max(0, tabs.findIndex(tab => tab.value === filters.state)) * 100}%)`, opacity: filters.state === 'UPDATING' ? 0 : 1 }" />
    </div>
    <form class="face-directory-toolbar" @submit.prevent="search">
      <el-input v-model="filters.keyword" placeholder="搜索姓名或账号..." aria-label="搜索姓名或账号" :prefix-icon="Search" clearable :maxlength="100" />
      <el-select v-model="filters.department" placeholder="全部部门" aria-label="部门筛选" popper-class="face-center-popper" clearable><el-option v-for="department in result.departments || []" :key="department" :value="department" :label="department" /></el-select>
      <el-select v-model="filters.sort" aria-label="最近更新时间排序" popper-class="face-center-popper"><el-option value="updatedAtDesc" label="最近更新优先" /><el-option value="updatedAtAsc" label="最早更新优先" /></el-select>
      <el-dropdown trigger="click" popper-class="face-center-popper" @command="advanced"><el-button :icon="Filter" :class="{ 'filter-active': filters.state === 'UPDATING' }" aria-label="高级筛选">筛选</el-button><template #dropdown><el-dropdown-menu><el-dropdown-item command="UPDATING">{{ filters.state === 'UPDATING' ? '✓ ' : '' }}更新中</el-dropdown-item><el-dropdown-item command="reset" divided>清除全部筛选</el-dropdown-item></el-dropdown-menu></template></el-dropdown>
      <el-button :icon="Refresh" aria-label="刷新人员列表" title="刷新" :loading="loading" @click="load" />
    </form>
    <div v-if="filters.state === 'UPDATING'" class="face-active-filter">当前筛选：更新中 <button @click="filters.state = ''" aria-label="清除更新中筛选">×</button></div>
    <el-alert v-if="error" :title="error" type="error" :closable="false" show-icon />
    <el-table ref="table" v-loading="loading" :data="result.items || []" class="face-people-table" row-key="account.userId" empty-text="没有符合条件的人员" height="100%" :row-class-name="rowClass" @row-click="row => choose(row, 'overview')">
      <el-table-column label="用户" min-width="190"><template #default="{ row }"><div class="face-person"><el-avatar :size="30">{{ (row.account.realName || row.account.username || '?').slice(0, 1) }}</el-avatar><div><button class="face-person-name" @click.stop="choose(row, 'overview')">{{ row.account.realName || '未填写姓名' }}</button><small>{{ row.account.username }}</small></div></div></template></el-table-column>
      <el-table-column label="所属部门" min-width="100"><template #default="{ row }"><span class="face-cell-muted">{{ row.account.department || '未分配' }}</span></template></el-table-column>
      <el-table-column label="人脸绑定状态" width="115"><template #default="{ row }"><span class="face-state" :class="faceState(row).type"><i />{{ faceState(row).text }}</span></template></el-table-column>
      <el-table-column label="最近更新" min-width="156"><template #default="{ row }"><span class="face-cell-time">{{ row.managementState === 'UNBOUND' ? '—' : faceTime(row.updatedAt) }}</span></template></el-table-column>
      <el-table-column label="操作" width="100" fixed="right"><template #default="{ row }"><div class="face-row-actions" @click.stop><el-button link type="primary" :disabled="!row.enrolled && !canCapture(row)" @click="choose(row, row.enrolled ? 'overview' : 'capture')">{{ row.enrolled ? '管理' : '录入' }}</el-button><el-dropdown trigger="click" popper-class="face-center-popper" @command="action => choose(row, action)"><el-button text :icon="MoreFilled" :aria-label="`${row.account.realName || row.account.username}的更多操作`" /><template #dropdown><el-dropdown-menu><el-dropdown-item command="overview">查看详情</el-dropdown-item><el-dropdown-item :disabled="!canCapture(row)" command="capture">{{ row.enrolled ? '更新人脸' : '录入人脸' }}</el-dropdown-item><el-dropdown-item v-if="row.enrolled" :disabled="!canCapture(row)" command="capture">重新采集</el-dropdown-item><el-dropdown-item v-if="String(row.account.userId) === String(currentUserId) && row.enrolled" :disabled="!canCapture(row)" command="test">人脸匹配测试</el-dropdown-item><el-dropdown-item command="audit">查看操作记录</el-dropdown-item><el-dropdown-item v-if="(row.enrolled || row.pendingCleanup) && row.state !== 'ENROLLING'" command="delete" divided class="face-menu-danger">{{ row.enrolled ? '删除人脸绑定' : '重试远端清理' }}</el-dropdown-item></el-dropdown-menu></template></el-dropdown></div></template></el-table-column>
    </el-table>
    <div class="face-directory-footer"><span aria-live="polite">{{ loading ? '正在更新…' : `共 ${result.total ?? '—'} 位人员` }}</span><el-pagination v-model:current-page="page" v-model:page-size="pageSize" class="face-pagination" popper-class="face-center-popper" :page-sizes="[10, 20, 50]" :total="result.total || 0" layout="sizes, prev, pager, next" size="small" @current-change="load" @size-change="search" /></div>
  </section>
</template>
<script setup>
import { nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { Search, Refresh, Filter, MoreFilled } from '@element-plus/icons-vue'
import { facePeople } from '@/api/face'
import { faceState, faceTime } from './facePresentation'
const props = defineProps({ currentUserId: [String, Number], selectedId: [String, Number], captureAvailable: Boolean })
const emit = defineEmits(['select'])
const filters = reactive({ keyword: '', department: '', state: '', sort: 'updatedAtDesc' })
const page = ref(1), pageSize = ref(20), result = ref({}), loading = ref(false), error = ref(''), table = ref(null), highlight = ref(null)
const tabs = [{ key: 'total', label: '全部人员', value: '' }, { key: 'bound', label: '已绑定', value: 'BOUND' }, { key: 'unbound', label: '未绑定', value: 'UNBOUND' }, { key: 'abnormal', label: '异常', value: 'ERROR' }]
let generation = 0, debounce, highlightTimer
const canCapture = row => props.captureAvailable && row.account.accountStatus === 1 && row.state !== 'ENROLLING' && !row.pendingCleanup && !row.serviceMismatch
const choose = (row, action) => emit('select', row, action)
const rowClass = ({ row }) => [String(row.account.userId) === String(props.selectedId) ? 'face-row-selected' : '', row.account.userId === highlight.value ? 'face-row-highlight' : ''].join(' ')
async function load() {
  const current = ++generation; loading.value = true; error.value = ''
  try { const data = await facePeople({ ...filters, page: page.value, pageSize: pageSize.value }); if (current === generation) { result.value = data; if (page.value > 1 && !data.items?.length) { page.value = Math.max(1, Math.ceil(data.total / pageSize.value)); await load() } } }
  catch (err) { if (current === generation) { error.value = err.message || '人员列表加载失败'; result.value = {} } }
  finally { if (current === generation) loading.value = false }
}
function search() { clearTimeout(debounce); page.value = 1; load(); table.value?.setScrollTop(0) }
function advanced(command) { if (command === 'reset') Object.assign(filters, { keyword: '', department: '', state: '', sort: 'updatedAtDesc' }); else filters.state = command }
async function refresh(userId) { const scroll = table.value?.$el.querySelector('.el-scrollbar__wrap')?.scrollTop || 0; await load(); await nextTick(); table.value?.setScrollTop(scroll); highlight.value = userId; clearTimeout(highlightTimer); highlightTimer = setTimeout(() => highlight.value = null, 2400) }
watch(() => filters.keyword, () => { generation++; clearTimeout(debounce); debounce = setTimeout(search, 300) })
watch(() => [filters.department, filters.state, filters.sort], search)
onMounted(load); onBeforeUnmount(() => { generation++; clearTimeout(debounce); clearTimeout(highlightTimer) })
defineExpose({ refresh })
</script>
<style scoped src="./face-people.css"></style>
