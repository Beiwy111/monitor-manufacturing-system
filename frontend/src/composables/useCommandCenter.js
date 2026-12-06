import { ref, shallowRef, onMounted, onBeforeUnmount } from 'vue'
import request from '@/utils/request'

export function useCommandCenter() {
  const data=shallowRef(null),loading=ref(false),error=ref(''),lastUpdated=ref(''),now=ref(new Date())
  let poll,clock,disposed=false,abort
  async function refresh(){
    if(loading.value || disposed)return
    loading.value=true;abort=new AbortController()
    try {
      const result=await request.get('/mes/dashboard/command-center',{silent:true,signal:abort.signal})
      if(disposed)return
      data.value=result;error.value='';lastUpdated.value=new Date(result.refreshTime).toLocaleTimeString('zh-CN',{hour12:false,timeZone:'Asia/Shanghai'})
    }catch(e){if(!disposed)error.value=data.value?'同步中断，正在显示上次成功快照。':'业务数据暂时无法加载，请检查后端服务并重试。'}
    finally{if(!disposed)loading.value=false}
  }
  onMounted(()=>{refresh();poll=setInterval(()=>{if(!document.hidden)refresh()},30000);clock=setInterval(()=>{now.value=new Date()},1000)})
  onBeforeUnmount(()=>{disposed=true;abort?.abort();clearInterval(poll);clearInterval(clock)})
  return {data,loading,error,lastUpdated,now,refresh}
}
