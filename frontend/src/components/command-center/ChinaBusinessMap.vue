<template><div ref="host" class="business-map" aria-label="中国业务分布地图" /><p v-if="error" class="map-error" role="alert">{{ error }} <button @click="render">重试</button></p></template>
<script setup>
import { ref, onMounted, onBeforeUnmount, watch } from 'vue'
import * as echarts from 'echarts'
import { loadChina, buildConnections } from './commandCenterModel.mjs'
const props=defineProps({cities:{type:Array,default:()=>[]},selectedCode:String,origin:Object})
const emit=defineEmits(['select'])
const host=ref(null),error=ref('')
let chart,observer,disposed=false
async function render(){
  try {
    const geo=await loadChina();if(disposed)return
    error.value=''
    if(!echarts.getMap('command-center-china'))echarts.registerMap('command-center-china',geo)
    if(!chart){chart=echarts.init(host.value);chart.on('click',params=>{if(params.data?.code)emit('select',{type:'city',code:params.data.code})})}
    const arcs=buildConnections(props.cities,props.selectedCode,props.origin)
    const motion=!window.matchMedia('(prefers-reduced-motion: reduce)').matches
    chart.setOption({
      backgroundColor:'transparent',animation:motion,
      tooltip:{trigger:'item',backgroundColor:'#0c2435',borderColor:'#2c6071',textStyle:{color:'#cee9f2'},formatter:params=>{
        const c=props.cities.find(city=>city.code===params.data?.code)
        return c?`${c.name}<br/>客户 ${c.customerCount} 家 · 订单 ${c.orderCount} 单<br/>订购 ${Number(c.quantity).toLocaleString()} 台${c.resolution==='province'?'<br/>仅定位至省级':''}`:params.name
      }},
      geo:{map:'command-center-china',roam:true,zoom:1.12,top:'13%',bottom:'12%',layoutCenter:['50%','52%'],layoutSize:'100%',
        itemStyle:{areaColor:'#11354b',borderColor:'#3d8da5',borderWidth:.8,shadowColor:'#177797',shadowBlur:17,shadowOffsetY:9},
        emphasis:{itemStyle:{areaColor:'#1c5772'},label:{show:false}},label:{show:false}},
      series:[
        {type:'lines',coordinateSystem:'geo',zlevel:1,silent:true,lineStyle:{color:'#f6c76b',width:8,opacity:.13,curveness:.25},data:arcs.map(c=>({coords:[[c.from.longitude,c.from.latitude],[c.to.longitude,c.to.latitude]]}))},
        {type:'lines',coordinateSystem:'geo',zlevel:2,effect:{show:motion,period:3.8,trailLength:.32,symbol:'circle',symbolSize:7,color:'#fff4bd'},lineStyle:{color:'#ffd77a',width:2.5,opacity:.97,curveness:.25,shadowBlur:8,shadowColor:'#edac54'},data:arcs.map(c=>({coords:[[c.from.longitude,c.from.latitude],[c.to.longitude,c.to.latitude]]}))},
        {type:'effectScatter',coordinateSystem:'geo',zlevel:3,rippleEffect:{scale:4,brushType:'stroke'},showEffectOn:motion?'render':'emphasis',
          symbolSize:value=>10+Math.min(12,Math.sqrt(value[2])*2),
          label:{show:true,formatter:params=>params.name.replace(/市$/,''),position:'top',color:'#e9f6ff',fontSize:15,fontWeight:600,fontFamily:'Noto Sans SC Variable, sans-serif',distance:10},
          itemStyle:{color:'#78dfeb',shadowColor:'#44c5e6',shadowBlur:12},
          data:props.cities.map(c=>({name:c.name,code:c.code,value:[c.longitude,c.latitude,c.orderCount],itemStyle:{color:c.code===props.selectedCode?'#ffce8b':'#78dfeb'}}))},
      ],
    },true)
  }catch(e){error.value='中国地图资源加载失败，请重试。'}
}
onMounted(()=>{render();observer=new ResizeObserver(()=>chart?.resize());observer.observe(host.value)})
watch(()=>[props.cities,props.selectedCode,props.origin],render)
onBeforeUnmount(()=>{disposed=true;observer?.disconnect();chart?.dispose()})
</script>
<style scoped>.business-map{position:absolute;inset:0}.map-error{position:absolute;top:45%;width:100%;text-align:center;color:#e9be8e}.map-error button{color:inherit;background:transparent;border:1px solid #577487;cursor:pointer}</style>
