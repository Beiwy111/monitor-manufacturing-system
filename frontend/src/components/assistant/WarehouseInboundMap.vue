<script setup>
defineProps({ value: Object, selected: String, disabled: Boolean })
defineEmits(['select'])
</script>
<template>
  <section class="inbound-map" aria-label="成品仓库位图" v-if="value">
    <header><strong>成品仓库位图</strong><span>共 {{ value.total }} 格 · 已占用 {{ value.occupied }} · 空闲 {{ value.free }}</span></header>
    <p>绿色为空闲，红色为占用；选择库位后仍需确认入库。</p>
    <div class="locations" v-for="zone in value.zones" :key="zone.code">
      <article v-for="location in zone.locations" :key="location.id">
        <strong>{{ location.name }}</strong>
        <div class="bins">
          <button v-for="bin in location.bins" :key="bin.id" type="button"
            :class="{ occupied: bin.occupied > 0, selected: selected === bin.id }"
            :disabled="disabled || bin.occupied > 0" :aria-pressed="selected === bin.id"
            :aria-label="`${bin.id} ${bin.occupied ? '已占用' : '空闲'}`"
            :title="`${bin.slotLabel} ${bin.materialName || ''}`" @click="$emit('select', bin.id)">
            <span>{{ bin.rowNo }} 层 {{ bin.colNo }} 格</span><small>{{ bin.id }}</small><b>{{ bin.occupied ? '占用' : selected === bin.id ? '已选' : '空闲' }}</b>
          </button>
        </div>
      </article>
    </div>
  </section>
</template>
<style scoped>
.inbound-map { margin:12px 0; padding:16px; border:1px solid var(--aw-border,#dce4ef); border-radius:10px; background:white; }
header { display:flex; flex-wrap:wrap; justify-content:space-between; gap:8px; } header span,p { font-size:12px; color:#64748b; }
.locations { display:grid; grid-template-columns:repeat(auto-fit,minmax(min(100%,300px),1fr)); gap:16px; } article>strong { display:block; margin:10px 0; font-size:13px; }
.bins { display:grid; grid-template-columns:repeat(3,minmax(0,1fr)); gap:8px; max-height:350px; overflow:auto; padding:3px; }
button { display:grid; gap:4px; padding:9px 5px; border:1px solid #b4ddca; border-radius:6px; background:#edf8f1; color:#24634b; cursor:pointer; transition:background .2s,border-color .2s; }
small { font-size:10px; } b { font-size:11px; } .occupied { background:#fee9e8; border-color:#f2b0ac; color:#a73e38; cursor:default; }
.selected { outline:2px solid #315cf5; outline-offset:1px; } button:disabled:not(.occupied) { cursor:default; }
</style>
