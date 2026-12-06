<script setup>import VisualSurface from './VisualSurface.vue'</script>
<template><div class="aurora-background"><VisualSurface kind="aurora" /></div></template>
<style scoped>.aurora-background{position:absolute;inset:0;overflow:hidden;pointer-events:none;z-index:0;mask-image:linear-gradient(transparent,#000 15%,#000 80%,transparent)}</style>
