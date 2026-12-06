// A single pointer event updates CSS variables; no per-card RAF or global listener.
export const vSpotlight = {
  mounted(el){
    const move=e=>{
      if(e.pointerType==='touch'||matchMedia('(prefers-reduced-motion: reduce)').matches)return
      const r=el.getBoundingClientRect(),x=(e.clientX-r.left)/r.width,y=(e.clientY-r.top)/r.height
      el.style.setProperty('--spot-x',`${x*100}%`);el.style.setProperty('--spot-y',`${y*100}%`)
      el.style.setProperty('--tilt-x',`${(y-.5)*-5}deg`);el.style.setProperty('--tilt-y',`${(x-.5)*5}deg`)
    }
    const reset=()=>{el.style.setProperty('--tilt-x','0deg');el.style.setProperty('--tilt-y','0deg')}
    el.addEventListener('pointermove',move,{passive:true});el.addEventListener('pointerleave',reset)
    el._spotlightDispose=()=>{el.removeEventListener('pointermove',move);el.removeEventListener('pointerleave',reset)}
  },unmounted(el){el._spotlightDispose?.()},getSSRProps(){return {}}
}
