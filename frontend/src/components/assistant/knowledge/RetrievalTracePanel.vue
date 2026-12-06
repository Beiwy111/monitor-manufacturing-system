<script setup>
import { computed } from 'vue'
import { ArrowUpRight, Check, CircleAlert, Clock3, Route } from 'lucide-vue-next'
const props=defineProps({trace:{type:Object,default:()=>({})},nodes:{type:Array,default:()=>[]}})
const emit=defineEmits(['focus'])
const byId=computed(()=>new Map(props.nodes.map(node=>[node.id,node])))
const statusNames={RUNNING:'正在执行',COMPLETED:'已完成',FAILED:'失败',SKIPPED:'已跳过',CANCELLED:'已取消',INTERRUPTED:'已中断',NOT_OBSERVED:'未观察到完成',NO_MATCHES:'无匹配证据',UNAVAILABLE:'检索不可用'}
const stages=computed(()=>props.trace.stages||[])
const references=stage=>(stage.nodeIds||[]).map(id=>byId.value.get(id)).filter(Boolean)
</script>

<template>
  <section class="retrieval-trace" aria-label="真实检索过程">
    <div class="trace-heading"><Route aria-hidden="true"/><h3>检索轨迹</h3><span v-if="trace.available">{{statusNames[trace.status]||'已记录'}}</span></div>
    <p v-if="trace.invalidated" class="trace-empty">本轮证据已失效，无法展示原检索轨迹。</p>
    <p v-else-if="!trace.available" class="trace-empty">本轮尚无可核验的检索事件或结果回执。</p>
    <template v-else>
      <p class="trace-note">{{trace.source==='history'?'历史检索记录':trace.source==='receipt'?'本次检索回执':'本轮已观察记录'}} · {{trace.evidenceIds?.length||0}} 个证据片段。完成回执仅确认已返回的结果。</p>
      <ol class="trace-stages">
        <li v-for="stage in stages" :key="`${stage.agentId}:${stage.id}`" :data-stage="stage.id" :data-status="stage.status">
          <div class="stage-title"><Check v-if="stage.status==='COMPLETED'" aria-hidden="true"/><CircleAlert v-else-if="stage.status==='FAILED'" aria-hidden="true"/><Clock3 v-else aria-hidden="true"/>
            <strong>{{stage.label}}</strong><small>{{statusNames[stage.status]||stage.status}}</small></div>
          <div class="stage-meta"><span>{{stage.receiptOnly?'完成回执':trace.source==='live'?'实时事件':'阶段记录'}}</span><span v-if="stage.agentId">{{stage.agentId}}</span><span v-if="stage.hops?.length">{{stage.hops.join(' / ')}} 跳</span></div>
          <details v-if="references(stage).length" :open="stage.status==='RUNNING'">
            <summary>关联 {{references(stage).length}} 个节点</summary>
            <button v-for="node in references(stage)" :key="node.id" type="button" @click="emit('focus',node.id)"><span>{{node.label||node.id}}</span><ArrowUpRight aria-hidden="true"/></button>
          </details>
          <p v-else class="stage-empty">此阶段没有当前图谱中可定位的节点。</p>
        </li>
      </ol>
    </template>
  </section>
</template>

<style scoped>
.retrieval-trace{font-size:13px;color:var(--ks-text,#1f2937)}.trace-heading,.stage-title,.stage-meta{display:flex;align-items:center;gap:6px}.trace-heading svg{width:17px;color:var(--ks-deep,#163b85)}.trace-heading h3{margin:0;font-size:16px}.trace-heading>span{margin-left:auto;font-size:11px;color:var(--ks-secondary,#4b5563)}.trace-note,.trace-empty{margin:10px 0;color:var(--ks-secondary,#4b5563);line-height:1.65}.trace-stages{margin:16px 0 0;padding:0;list-style:none}.trace-stages li{border-left:2px solid #dce6f1;padding:0 0 18px 13px;margin-left:5px}.stage-title svg{width:14px;height:14px;flex:none;color:#52799d}.stage-title strong{font-size:13px}.stage-title small{margin-left:auto;font-size:11px;white-space:nowrap;color:var(--ks-secondary,#4b5563)}.stage-meta{flex-wrap:wrap;margin:7px 0;color:var(--ks-secondary,#4b5563);font-size:11px}.stage-meta>span{padding:2px 5px;background:var(--ks-soft,#f6f8fb);border-radius:3px}summary{cursor:pointer;color:var(--ks-deep,#163b85);font-size:12px}button{display:flex;align-items:center;gap:6px;width:100%;padding:6px 0;border:0;border-bottom:1px solid var(--ks-border,#d8e0ea);text-align:left;background:none;color:var(--ks-text,#1f2937);font:inherit;cursor:pointer}button span{flex:1;overflow-wrap:anywhere}button svg{width:13px;height:13px;flex:none}button:hover{color:var(--ks-deep,#163b85)}button:focus-visible,summary:focus-visible{outline:2px solid var(--ks-brand,#2457e6);outline-offset:2px}.stage-empty{font-size:11px;color:var(--ks-secondary,#4b5563);line-height:1.5;margin:6px 0}
</style>
