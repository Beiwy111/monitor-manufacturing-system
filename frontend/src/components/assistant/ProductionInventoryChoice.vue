<script setup>
defineProps({ value: { type: Object, required: true } })
const metrics = [['demand','订单需求'],['onHand','成品在库'],['reserved','已预留'],['available','账面可用'],['stockQty','本次拟用库存'],['productionQty','本次新生产'],['remainingStock','使用后剩余可用']]
</script>
<template>
  <section class="inventory-choice" aria-label="订单库存与生产数量">
    <strong>{{ value.orderId }} · {{ value.productName || '订单成品' }}</strong>
    <dl><div v-for="[key,label] in metrics" :key="key"><dt>{{ label }}</dt><dd>{{ value[key] == null ? '—' : `${value[key]} 台` }}</dd></div></dl>
    <p>库存仅为本次履约测算，尚未预留、扣减或发运；新生产部分需确认生产计划。发运前还需核对质量放行。</p>
    <details v-if="value.records?.length"><summary>库存依据 · {{ value.records.length }} 条记录</summary>
      <div class="inventory-records"><table><thead><tr><th>记录 ID</th><th>仓库</th><th>批次</th><th>在库</th><th>预留</th><th>可用</th></tr></thead><tbody>
        <tr v-for="row in value.records" :key="row.inventoryId"><td>{{ row.inventoryId }}</td><td>{{ row.warehouse || '—' }}</td><td>{{ row.batchNo || '—' }}</td><td>{{ row.onHand ?? '—' }}</td><td>{{ row.reserved ?? '—' }}</td><td>{{ row.available ?? '—' }}</td></tr>
      </tbody></table></div>
    </details>
  </section>
</template>
<style scoped>
.inventory-choice{border:1px solid var(--aw-border);border-radius:10px;padding:16px;margin:8px 0 12px;background:#fff;color:var(--aw-text);font-size:13px}.inventory-choice dl{display:grid;grid-template-columns:repeat(auto-fit,minmax(130px,1fr));gap:12px;margin:14px 0}.inventory-choice dt{color:var(--aw-muted);font-size:12px}.inventory-choice dd{margin:4px 0;font-weight:600}.inventory-choice p{color:var(--aw-muted);font-size:12px;line-height:1.6}.inventory-records{overflow:auto}.inventory-choice table{border-collapse:collapse;width:100%;font-size:12px}.inventory-choice th,.inventory-choice td{text-align:left;padding:7px;border-bottom:1px solid var(--aw-border);white-space:nowrap}.inventory-choice summary{cursor:pointer;color:var(--aw-muted)}
</style>
