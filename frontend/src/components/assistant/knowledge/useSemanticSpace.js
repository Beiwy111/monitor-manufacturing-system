import { computed, onBeforeUnmount, ref, shallowRef, watch } from 'vue'
import { readSemanticSpace, scopedSemanticSpace, semanticScope } from './semanticSpace.js'
export function useSemanticSpace(props,{source,jobId,catalog,graph,drawn,visualMode,dimension,mode,loading:datasetLoading}) {
 const data=shallowRef(null),loading=ref(false),error=ref('')
 let active,revision=0,previousScope=''
 const enabled=computed(()=>dimension.value==='3d'&&['galaxy','landscape'].includes(visualMode.value))
 async function refresh() {
  active?.abort();const current=++revision
  const scope=JSON.stringify([enabled.value,props.token,props.canIngest,source.value,jobId.value,
   ['catalog','all'].includes(source.value)?catalog.value?.release_id:
    [...new Set(graph.value.nodes.flatMap(node=>(node.evidence||[]).map(hit=>hit.release_id).filter(Boolean)))].sort()])
  // A same-authority graph addition keeps the existing projection visible while
  // its replacement loads. Account, permission and source changes never do.
  if(scope!==previousScope||!enabled.value||!props.token)data.value=null
  previousScope=scope;error.value='';loading.value=false
  if(!enabled.value||!props.token||datasetLoading.value||!graph.value.nodes.length) return
  const controller=active=new AbortController()
  loading.value=true
  try{
   const params=semanticScope(source.value,props.canIngest,jobId.value)
   if(params.scope!=='uploads'){
    const releases=new Set(graph.value.nodes.flatMap(node=>(node.evidence||[]).map(hit=>hit.release_id).filter(Boolean)))
    const release=['catalog','all'].includes(source.value)?catalog.value?.release_id:releases.size===1?[...releases][0]:null
    if(release)params.releaseId=release
   }
   const result=await readSemanticSpace(props.token,params,controller.signal)
   if(!controller.signal.aborted&&current===revision)data.value=result
  }catch(e){if(!controller.signal.aborted&&current===revision)error.value=e.message}
  finally{if(current===revision)loading.value=false}
 }
 // Synchronous invalidation prevents old account/scope coordinates leaking for a frame.
 watch([enabled,source,jobId,()=>props.token,()=>props.canIngest,()=>catalog.value?.release_id,graph,datasetLoading],refresh,{flush:'sync',immediate:true})
 const space=computed(()=>scopedSemanticSpace(data.value,mode?.value==='graph'?[]:drawn.value.nodes))
 onBeforeUnmount(()=>{revision++;active?.abort();data.value=null})
 return {space,loading,error,refresh}
}

