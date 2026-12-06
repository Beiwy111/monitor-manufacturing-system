<script setup>
import VisualSurface from './VisualSurface.vue'
import DisplayMark from '../DisplayMark.vue'
defineProps({state:{type:String,default:'idle'}})
</script>
<template><VisualSurface kind="core" :state="state"><DisplayMark class="core-fallback" /></VisualSurface></template>
<style scoped>.core-fallback{width:42px;height:42px;color:#4779cf;filter:drop-shadow(0 5px 12px #659cff44)}</style>
