import { onScopeDispose, ref, shallowRef, watch } from 'vue'
import { readNeo4jGraph } from './neo4jGraph.js'

export function useNeo4jGraph(props,request=readNeo4jGraph) {
  const scope=ref('uploads'),documentId=ref(''),graph=shallowRef(null),documents=ref([]),loading=ref(false),error=ref('')
  let controller,serial=0,disposed=false
  function cancel(){serial++;controller?.abort();loading.value=false}
  async function refresh(){
    cancel()
    if(disposed||!props.visible||!props.token) return
    const version=serial
    controller=new AbortController()
    loading.value=true;error.value=''
    try {
      const value=await request(props.token,{scope:scope.value,documentId:documentId.value},controller.signal)
      if(version!==serial||disposed) return
      graph.value=value;documents.value=value.documents
    } catch(reason){
      if(version===serial&&!disposed&&reason.name!=='AbortError') {
        error.value=reason.message||'Neo4j 图谱读取失败。'
        graph.value=null;documents.value=[]
      }
    } finally {if(version===serial&&!disposed)loading.value=false}
  }
  watch([scope,()=>props.token],()=>{cancel();documentId.value='';documents.value=[];graph.value=null},{flush:'sync'})
  watch(documentId,()=>{cancel();graph.value=null},{flush:'sync'})
  watch(()=>props.invalidation,()=>{cancel();graph.value=null;documents.value=[]},{deep:true,flush:'sync'})
  watch([scope,documentId,()=>props.token,()=>props.visible,()=>props.publication,()=>props.invalidation],()=>{
    if(props.visible) refresh()
    else cancel()
  },{immediate:true,deep:true})
  onScopeDispose(()=>{disposed=true;cancel()})
  return {scope,documentId,graph,documents,loading,error,refresh}
}
