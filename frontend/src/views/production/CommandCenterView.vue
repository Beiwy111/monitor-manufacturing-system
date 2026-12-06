<template>
  <section ref="screen" class="command-center" :class="{ 'is-fullscreen': fullscreen }" aria-label="智能制造运营中心">
    <div ref="artboard" class="cc-artboard" :style="{ transform: `translate(-50%, -50%) scale(${artboardScale})` }">
      <svg class="cc-background-lines" viewBox="0 0 2160 1200" aria-hidden="true">
        <defs><pattern id="mes-diagonal-grid" width="460" height="360" patternUnits="userSpaceOnUse"><path d="M-80 0 280 360M70-80 510 360M-100 210 240-130" fill="none" stroke="#96b1c0" stroke-opacity=".07" stroke-width="4" /></pattern></defs>
        <rect width="2160" height="1200" fill="url(#mes-diagonal-grid)" />
        <path d="M52 130V440L28 468V520L52 548V1186M52 132H90M52 1170H90" fill="none" stroke="#779eae" stroke-width="1.2" opacity=".6" />
        <g fill="#a5dce4" opacity=".6"><circle cx="55" cy="121" r="2"/><circle cx="52" cy="583" r="2"/><circle cx="2070" cy="108" r="4"/><circle cx="2102" cy="162" r="2"/><circle cx="1978" cy="143" r="1.5"/></g>
      </svg>

      <div class="cc-world-stage cc-hero" :class="{ 'cc-world-stage--inset': mode!=='globe' }">
        <ChinaBusinessMap v-if="mode==='china'" :cities="cities" :selected-code="selectedCode" :origin="data?.origin" @select="handleSelection" />
        <CommandScene v-else-if="data" ref="scene" :mode="mode" :paused="paused" :cities="cities" :workshops="workshops" :selected-code="selectedCode" :origin="data?.origin" @select="handleSelection" @fallback="setMode('china')" />
        <div v-else class="cc-scene-loading"><span class="cc-orbit"/><p>{{ error?'等待连接业务数据库':'正在加载 MES 业务全景' }}</p></div>
      </div>

      <header class="cc-header">
        <img class="cc-header-art" src="/command-center/population-header.webp" alt="" />
        <div class="cc-header-controls">
          <button v-if="mode==='globe'" :aria-label="paused?'继续地球动态效果':'暂停地球动态效果'" :aria-pressed="paused" @click="toggleMotion"><Play v-if="paused" :size="23"/><Pause v-else :size="23"/></button>
          <button :aria-label="fullscreen?'退出大屏全屏':'全屏展示大屏'" @click="toggleFullscreen"><Minimize v-if="fullscreen" :size="23"/><Maximize v-else :size="23"/></button>
          <button :disabled="loading" aria-label="刷新大屏数据" @click="refresh"><RefreshCw :size="21" :class="{spinning:loading}"/></button>
        </div>
        <h1 class="cc-masthead">MES 智能制造总览</h1>
        <div class="cc-clock"><span>{{ date }}</span><strong>{{ time }}</strong><i :class="{'warning':error}"/></div>
      </header>

      <div class="cc-data-grid">
        <section class="cc-panel cc-overview-panel">
          <div class="cc-panel__heading"><i class="cc-heading-orb"/><h2>订单总览</h2><small>Order overview</small><span class="cc-panel-dots">•••</span></div>
          <div class="cc-kpis">
            <div class="cc-primary-metric"><span class="cc-metric-icon"><ClipboardList :size="43"/></span><div><span>累计业务订单</span><strong>{{ data?format(summary.orderCount):'—' }}<small>单</small></strong></div></div>
            <div class="cc-primary-metric cc-gold"><span class="cc-metric-icon"><Monitor :size="43"/></span><div><span>显示器订购量</span><strong>{{ data?format(summary.orderedQty):'—' }}<small>台</small></strong></div></div>
          </div>
          <div class="cc-overview-caption">订单到交付 <small>累计有效业务 · 已剔除取消 / 驳回</small></div>
          <div class="cc-secondary-metrics">
            <div><span>订单金额</span><strong>{{ format(Number(summary.amount||0)/10000) }}<small>万元</small></strong><i/></div>
            <div><span>业务客户</span><strong>{{ summary.customerCount||0 }}<small>家</small></strong><i/></div>
            <div><span>已发货</span><strong>{{ format(summary.shippedQty||0) }}<small>台</small></strong><i/></div>
            <div class="cc-gold"><span>备货待发</span><strong>{{ format(summary.pendingShipQty||0) }}<small>台</small></strong><i/></div>
          </div>
        </section>

        <section class="cc-panel cc-region-panel">
          <div class="cc-panel__heading"><i class="cc-heading-orb"/><h2>全国业务覆盖</h2><small>Customer network</small><span class="cc-panel-dots">•••</span></div>
          <div class="cc-reach"><span>覆盖地区 <b>{{ summary.cityCount||0 }}</b> 个</span><span>已定位客户 <b>{{ summary.mappedCustomerCount||0 }}</b> 家</span></div>
          <div class="cc-city-list">
            <div v-if="!cities.length" class="cc-empty">{{ loading?'正在读取客户地理信息…':'暂无可定位的客户地址' }}</div>
            <button v-for="(city,index) in cities" :key="city.code" class="cc-city" :class="{selected:selectedCode===city.code}" @click="selectCity(city.code)">
              <i class="cc-city-diamond"/><span class="cc-city__name">{{ city.name }}<small>{{ city.customerCount }} 家客户{{ city.resolution==='province'?' · 省级定位':'' }}</small></span>
              <i class="cc-city-bar"><b :style="{width:Math.max(4,Number(city.quantity)/maxCityQty*100)+'%'}"/></i><strong>{{ format(city.quantity) }}<small>台</small></strong>
            </button>
          </div>
          <div class="cc-region-note"><span>{{ summary.unlocatedOrders||0 }} 单地址待完善 · 仍计入总量</span><button v-if="selectedCode" @click="selectedCode=''">查看全国 ↗</button></div>
        </section>

        <section class="cc-panel cc-equipment-panel">
          <div class="cc-panel__heading"><i class="cc-heading-orb"/><h2>设备运行态势</h2><small>Equipment status</small><span class="cc-panel-dots">•••</span></div>
          <div class="cc-equipment"><div class="cc-equipment__ring"><CommandChart v-if="data" :option="equipmentOption"/><div><b>{{ format(productionSummary.equipmentTotal||0) }}</b><small>设备总量 / 台</small></div></div>
            <div class="cc-equipment__list"><span><i class="dot-green"/>运行<strong>{{ productionSummary.running||0 }}<small>台</small></strong></span><span><i class="dot-blue"/>待机<strong>{{ productionSummary.idle||0 }}<small>台</small></strong></span><span><i class="dot-amber"/>故障<strong>{{ productionSummary.fault||0 }}<small>台</small></strong></span><span><i class="dot-muted"/>其他<strong>{{ otherEquipment }}<small>台</small></strong></span></div>
          </div>
        </section>

        <section class="cc-panel cc-production-panel">
          <div class="cc-panel__heading"><i class="cc-heading-orb"/><h2>生产工序监控</h2><small>Process progress</small><span class="cc-panel-dots">•••</span></div>
          <div class="cc-production-caption">当前派工批次进度 <span>{{ productionSummary.activeWorkshops||0 }} / {{ workshops.length }} 车间运行</span></div>
          <div class="cc-stage-grid"><button v-for="(stage,index) in stages" :key="stage.key" class="cc-stage" @click="selectStage(stage)"><span class="cc-stage__number">{{ String(index+1).padStart(2,'0') }}</span><div><span>{{ stage.name }}</span><i><b :style="{width:stage.progress+'%'}" :class="{'warning':stage.fault}"/></i></div><strong>{{ stage.progress }}<small>%</small></strong></button></div>
          <p v-if="!stages.length" class="cc-empty">等待生产车间快照</p>
        </section>

        <section class="cc-panel cc-trend-panel"><div class="cc-panel__heading"><i class="cc-heading-orb"/><h2>订单需求趋势</h2><small>Demand / last 6 months</small><span class="cc-panel-dots">•••</span></div><div class="cc-trend-chart"><CommandChart v-if="data" :option="trendOption"/><span v-else class="cc-empty">等待业务数据</span></div></section>

        <section class="cc-panel cc-order-panel"><div class="cc-panel__heading"><i class="cc-heading-orb"/><h2>{{ selectedCity?`${selectedCity.name} · 关联订单`:'最新业务订单' }}</h2><small v-if="!selectedCity">Business stream</small><button v-if="selectedCode" class="cc-text-btn" @click="selectedCode=''">返回全国</button><span v-else class="cc-panel-dots">•••</span></div>
          <div class="cc-order-table"><div class="cc-order-table__head"><span>客户 / 订单</span><span>业务地区</span><span>订购量</span><span>状态</span></div><div v-for="order in displayedOrders.slice(0,4)" :key="order.orderNo" class="cc-order-row"><span :title="order.customerName"><b>{{ order.customerName||'未命名客户' }}</b><small>{{ order.orderNo }}</small></span><span>{{ order.city }}</span><strong>{{ format(order.quantity) }}<small> 台</small></strong><span><i class="cc-status" :class="{'cc-status--active':order.status==='PRODUCING'}">{{ orderStatus(order.status) }}</i></span></div><div v-if="!displayedOrders.length" class="cc-empty">{{ loading?'正在读取订单…':'该地区暂无订单记录' }}</div></div>
        </section>
      </div>

      <div v-if="selectedWorkshop" class="cc-selection"><button aria-label="关闭车间详情" @click="workshopSelection=null">×</button><strong>{{ selectedWorkshop.name }}</strong><span>{{ selectedWorkshop.status==='abnormal'?'异常':selectedWorkshop.isRunning?'生产中':'待机' }} · 设备 {{ selectedWorkshop.total }} 台</span><div>当前派工批次进度 {{ format(selectedWorkshop.completedQty) }} / {{ format(selectedWorkshop.plannedQty) }} 台</div><small>{{ selectedWorkshop.workOrderNo||'当前未关联工单' }}</small></div>
      <button class="cc-reset" aria-label="重置三维视角" @click="scene?.reset()"><span>复位</span></button>
      <nav class="cc-view-controls" aria-label="大屏视图"><button :class="{active:mode==='globe'}" @click="setMode('globe')"><Globe2 :size="18"/>全国业务分布</button><button :class="{active:mode==='china'}" @click="setMode('china')"><MapPin :size="18"/>中国地图</button><button :class="{active:mode==='factory'}" @click="setMode('factory')"><Factory :size="18"/>工厂产线全景</button></nav>
      <div class="cc-map-note">{{ mode==='factory'?'工艺布局示意 · 老化 / 终检 / 包装区域为示意':data?.origin?'工厂至客户覆盖':'客户覆盖示意 · 非物流轨迹' }}<small>{{ selectedCity?`观察地区：${selectedCity.name}`:'拖动旋转 · 滚轮缩放 · 点击城市' }}</small></div>
      <div class="cc-data-status"><i :class="{'warning':error}"/>{{ error?'数据待同步':loading?'正在同步':'数据库业务记录' }}<span v-if="lastUpdated">{{ lastUpdated }}</span><span v-if="summary.trainingOrderCount">含 {{ summary.trainingOrderCount }} 条实训/演示订单</span></div>
      <div v-if="error" class="cc-alert" role="alert">{{ error }}<button @click="refresh">重新同步</button></div>
    </div>
  </section>
</template>

<script setup>
import { ref, computed, onMounted, onBeforeUnmount } from 'vue'
import '@fontsource-variable/inter'
import '@fontsource-variable/jetbrains-mono'
import '@fontsource-variable/noto-sans-sc'
import { Pause, Play, Globe2, Factory, RefreshCw, Maximize, Minimize, MapPin, ClipboardList, Monitor } from 'lucide-vue-next'
import CommandScene from '@/components/command-center/CommandScene.vue'
import ChinaBusinessMap from '@/components/command-center/ChinaBusinessMap.vue'
import CommandChart from '@/components/command-center/CommandChart.vue'
import { selectedOrders, summarizeStages, workshopSelectionDetails } from '@/components/command-center/commandCenterModel.mjs'
import { useCommandCenter } from '@/composables/useCommandCenter'

const {data,loading,error,lastUpdated,now,refresh}=useCommandCenter()
const artboard=ref(null),scene=ref(null),artboardScale=ref(1),paused=ref(false)
let resizeObserver
const screen=ref(null),mode=ref('globe'),selectedCode=ref(''),workshopSelection=ref(null),fullscreen=ref(false)
const summary=computed(()=>data.value?.summary || {})
const cities=computed(()=>data.value?.cities || [])
const workshops=computed(()=>data.value?.production?.productionOverview?.workshops || [])
const stages=computed(()=>summarizeStages(workshops.value))
const selectedWorkshop=computed(()=>workshopSelectionDetails(workshops.value,workshopSelection.value))
const productionSummary=computed(()=>data.value?.production?.productionOverview?.summary || {})
const selectedCity=computed(()=>cities.value.find(c=>c.code===selectedCode.value))
const displayedOrders=computed(()=>selectedOrders(cities.value,selectedCode.value,data.value?.recentOrders || []))
const maxCityQty=computed(()=>Math.max(1,...cities.value.map(c=>Number(c.quantity))))
const otherEquipment=computed(()=>Math.max(0,(productionSummary.value.equipmentTotal||0)-(productionSummary.value.running||0)-(productionSummary.value.idle||0)-(productionSummary.value.fault||0)))
const time=computed(()=>now.value.toLocaleTimeString('zh-CN',{hour12:false,timeZone:'Asia/Shanghai'}))
const date=computed(()=>now.value.toLocaleDateString('zh-CN',{year:'numeric',month:'2-digit',day:'2-digit',timeZone:'Asia/Shanghai'}).replaceAll('/','.'))
const trendOption=computed(()=>({
  animation:!window.matchMedia('(prefers-reduced-motion: reduce)').matches,
  grid:{left:48,right:48,top:34,bottom:34},tooltip:{trigger:'axis',backgroundColor:'#0b2232',borderColor:'#315362',textStyle:{color:'#b8dce8'}},
  xAxis:{type:'category',boundaryGap:false,data:(data.value?.monthlyOrders||[]).map(m=>m.month.slice(5)+'月'),axisLine:{lineStyle:{color:'#193646'}},axisTick:{show:false},axisLabel:{color:'#bfd1e1',fontSize:14,fontWeight:500}},
  yAxis:[{type:'value',minInterval:1,splitNumber:3,axisLabel:{color:'#b9ccde',fontSize:14,fontWeight:500},splitLine:{lineStyle:{color:'#74869722',type:'dashed'}},axisLine:{show:false}},{type:'value',minInterval:1,splitNumber:3,axisLabel:{color:'#bdb794',fontSize:13},splitLine:{show:false},axisLine:{show:false}}],
  legend:{top:0,left:22,textStyle:{color:'#c8d9e8',fontSize:14,fontWeight:600},itemWidth:14,itemHeight:4},
  series:[{name:'订购量（台）',type:'bar',barWidth:15,data:(data.value?.monthlyOrders||[]).map(m=>Number(m.quantity)),lineStyle:{color:'#55cbe0',width:2},itemStyle:{color:{type:'linear',x:0,y:0,x2:0,y2:1,colorStops:[{offset:0,color:'#9ecddc'},{offset:1,color:'#2d485d'}]}},areaStyle:{color:{type:'linear',x:0,y:0,x2:0,y2:1,colorStops:[{offset:0,color:'#2b8ca04d'},{offset:1,color:'#2b8ca000'}]}}},{name:'订单数',type:'line',yAxisIndex:1,symbol:'none',lineStyle:{color:'#dfd3a4',width:1.6},data:(data.value?.monthlyOrders||[]).map(m=>Number(m.orderCount))}],
}))
const equipmentOption=computed(()=>({animation:!window.matchMedia('(prefers-reduced-motion: reduce)').matches,tooltip:{trigger:'item',backgroundColor:'#0b2232',borderColor:'#315362',textStyle:{color:'#b8dce8'}},series:[{type:'pie',radius:['62%','86%'],center:['50%','50%'],label:{show:false},emphasis:{scale:false},itemStyle:{borderColor:'#0a1e2c',borderWidth:3},data:[{name:'运行',value:productionSummary.value.running||0,itemStyle:{color:'#7eafbe'}},{name:'待机',value:productionSummary.value.idle||0,itemStyle:{color:'#4f6b89'}},{name:'故障',value:productionSummary.value.fault||0,itemStyle:{color:'#b9b18b'}},{name:'其他',value:otherEquipment.value,itemStyle:{color:'#294758'}}]}]}))
function format(v){return Number(v||0).toLocaleString('zh-CN',{maximumFractionDigits:2})}
function orderStatus(v){return {PENDING:'待审核',APPROVED:'已审核',PLAN_PENDING:'待排产',PLANNED:'已排产',PRODUCING:'生产中',COMPLETED:'已完成',SHIPPED:'已发货',DELIVERED:'已交付'}[v]||v||'待完善'}
function setMode(value){mode.value=value;workshopSelection.value=null}
function selectCity(code){selectedCode.value=selectedCode.value===code?'':code}
function selectStage(stage){mode.value='factory';workshopSelection.value={type:'stage',key:stage.key}}
function handleSelection(s){if(s.type==='city')selectCity(s.code);else workshopSelection.value=s}
function fitArtboard(){if(!screen.value)return;artboardScale.value=Math.min(screen.value.clientWidth/2160,screen.value.clientHeight/1200)}
function toggleMotion(){paused.value=!paused.value}
async function toggleFullscreen(){try{if(document.fullscreenElement)await document.exitFullscreen();else await screen.value.requestFullscreen()}catch{error.value='浏览器未允许进入全屏，请使用浏览器全屏快捷键。'}}
function syncFullscreen(){fullscreen.value=document.fullscreenElement===screen.value;requestAnimationFrame(fitArtboard)}
onMounted(()=>{document.addEventListener('fullscreenchange',syncFullscreen);resizeObserver=new ResizeObserver(fitArtboard);resizeObserver.observe(screen.value);fitArtboard()})
onBeforeUnmount(()=>{document.removeEventListener('fullscreenchange',syncFullscreen);resizeObserver?.disconnect()})
</script>

<style scoped src="./commandCenter.css"></style>
