<template><div ref="host" class="command-chart" /></template>
<script setup>
import { ref,watch,onMounted,onBeforeUnmount } from 'vue'
import * as echarts from 'echarts'
const props=defineProps({option:{type:Object,required:true}})
const host=ref(null)
let chart,observer
function render(){if(!chart)return;chart.setOption({textStyle:{fontFamily:'Inter Variable, Noto Sans SC Variable, sans-serif',fontWeight:500,color:'#c0d3e2'},...props.option},true)}
onMounted(()=>{chart=echarts.init(host.value);render();observer=new ResizeObserver(()=>chart.resize());observer.observe(host.value)})
watch(()=>props.option,render)
onBeforeUnmount(()=>{observer?.disconnect();chart?.dispose()})
</script>
<style scoped>.command-chart{height:100%;width:100%;min-height:90px}</style>
