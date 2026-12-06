<script setup>
defineProps({active:Boolean,busy:Boolean})
</script>
<template><span class="animated-border" :class="{active,busy}" aria-hidden="true"><i class="edge" /><i class="bloom" /><i class="spot" /></span></template>
<style scoped>
@property --edge-angle{syntax:'<angle>';initial-value:0deg;inherits:false}
.animated-border{position:absolute;inset:-1px;pointer-events:none;border-radius:inherit;overflow:visible}
.edge,.bloom,.spot{position:absolute;inset:0;border-radius:inherit;pointer-events:none}
.edge{padding:1px;background:conic-gradient(from var(--edge-angle),#a3c0ff22,#7198f3 12%,#b9a1f155 20%,#adc3f522 33%,#adc3f522 60%,#90bfff 75%,#adc3f522 90%);mask:linear-gradient(#fff 0 0) content-box,linear-gradient(#fff 0 0);mask-composite:exclude;animation:edge-orbit 8s linear infinite;opacity:.6}
.bloom{inset:-6px;background:conic-gradient(from var(--edge-angle),transparent,#a6c9ff1c,transparent,#c3acf918,transparent);filter:blur(12px);z-index:-1;opacity:.4;animation:edge-orbit 8s linear infinite;transition:opacity .3s}
.spot{background:radial-gradient(180px circle at var(--spot-x,50%) var(--spot-y,0%),#a4c7ff16,transparent);opacity:0;transition:opacity .3s}
.active .edge{opacity:1;animation-duration:4s}.active .bloom{opacity:1}.active .spot{opacity:1}.busy .edge{animation-duration:2.8s}
@keyframes edge-orbit{to{--edge-angle:360deg}}
@media(prefers-reduced-motion:reduce){.edge,.bloom{animation:none}.bloom{display:none}}
:global(html[data-mes-hidden]) .edge,:global(html[data-mes-hidden]) .bloom{animation-play-state:paused}
</style>
