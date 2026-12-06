import { onMounted, onUnmounted, watch } from 'vue'
import { useMesStore } from '@/stores/mes'
import { useUserStore } from '@/stores/user'
import { startProductionEvents } from '@/utils/productionEvents'

// One connection also covers full-screen production boards and assistant pages.
export function useProductionRealtime() {
  if (import.meta.env.VITE_TRAINING_REALTIME !== 'true') return
  const user = useUserStore(), mes = useMesStore()
  let stop = () => {}, stopWatch = () => {}, timer
  function changed(event) {
    window.clearTimeout(timer)
    timer = window.setTimeout(() => {
      window.dispatchEvent(new CustomEvent('mes:production-changed', { detail: event }))
      mes.hydrateFromApi({ force: true }).catch(() => {})
    }, 250)
  }
  onMounted(() => { stopWatch = watch(() => user.token, token => { stop(); stop = startProductionEvents({ token, onChange: changed }) }, { immediate: true }) })
  onUnmounted(() => { stopWatch(); stop(); window.clearTimeout(timer) })
}
