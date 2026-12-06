<script setup>
import { computed } from 'vue'
const props=defineProps({value:[String,Number]})
// Reveal the actual digits, never count through invented intermediate quantities.
const glyphs=computed(()=>String(props.value??'').split(''))
</script>
<template><span class="data-reveal" :aria-label="String(value)"><span v-for="(glyph,i) in glyphs" :key="`${value}-${i}`" aria-hidden="true" class="digit-window"><span :style="{'--digit-delay':`${Math.min(i,8)*22}ms`}">{{ glyph }}</span></span></span></template>
<style scoped>
.data-reveal{display:inline-block;vertical-align:bottom;white-space:pre}.digit-window{display:inline-block;overflow:hidden}.digit-window>span{display:inline-block;animation:digit-reveal .42s cubic-bezier(.2,.7,.2,1) both;animation-delay:var(--digit-delay)}
@keyframes digit-reveal{from{transform:translateY(90%);opacity:0}to{transform:translateY(0);opacity:1}}
@media(prefers-reduced-motion:reduce){.digit-window>span{animation:none}}
</style>
