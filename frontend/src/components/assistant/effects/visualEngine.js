import { WebGLRenderer, SRGBColorSpace, ACESFilmicToneMapping } from 'three'
import { makeScene } from './visualScenes'

// All welcome/brand/icon surfaces share ONE WebGL context. Copying the rendered
// viewport to small 2D canvases avoids a full-window transparent WebGL overlay.
const views = new Set()
let renderer, frame=0, frames=0, failed=false, listening=false
const lowPower = () => (navigator.hardwareConcurrency || 4) <= 4 || (navigator.deviceMemory || 8) <= 4
export const visualStats = () => ({ contexts:renderer?1:0, views:views.size, frames, running:!!frame,
  visibleViews:[...views].filter(v=>v.visible).length, failed })
function stop(){if(frame)cancelAnimationFrame(frame);frame=0}
function wake(){if(!frame && !document.hidden && !failed && [...views].some(v=>v.visible))frame=requestAnimationFrame(draw)}
function visibility(){document.documentElement.toggleAttribute('data-mes-hidden',document.hidden);document.hidden?stop():wake()}
function lose(){failed=true;stop();for(const v of views)v.fallback();}
function draw(now){
  frame=0
  if(document.hidden || failed)return
  try { for(const view of views){
    if(!view.visible || now-view.last<1000/view.fps)continue
    const {width,height}=view.canvas.getBoundingClientRect()
    if(!width || !height)continue
    const dpr=Math.min(devicePixelRatio||1,lowPower()?1:1.5)
    const scale=Math.min(dpr,(view.kind==='aurora'?768:512)/Math.max(width,height))
    const w=Math.max(1,Math.round(width*scale)),h=Math.max(1,Math.round(height*scale))
    if(view.canvas.width!==w || view.canvas.height!==h){view.canvas.width=w;view.canvas.height=h}
    const scene=view.scene
    if(scene.camera.isPerspectiveCamera){scene.camera.aspect=w/h;scene.camera.updateProjectionMatrix()}
    scene.update(now/1000,view.pointer,view.state())
    renderer.setRenderTarget(null);renderer.setViewport(0,0,w,h);renderer.clear()
    if(scene.render)scene.render(renderer,w,h);else renderer.render(scene.scene,scene.camera)
    view.context.clearRect(0,0,w,h)
    view.context.drawImage(renderer.domElement,0,1024-h,w,h,0,0,w,h)
    view.last=now;view.ready();frames++
  } } catch { lose();return }
  wake()
}
export function attachVisual(canvas,kind,state,ready,fallback){
  if(failed){fallback();return {dispose(){},pointer(){}}}
  try{
    if(!renderer){
      renderer=new WebGLRenderer({alpha:true,antialias:!lowPower(),powerPreference:'low-power'})
      renderer.setPixelRatio(1);renderer.setSize(1024,1024,false);renderer.setClearColor(0x000000,0)
      renderer.outputColorSpace=SRGBColorSpace;renderer.toneMapping=ACESFilmicToneMapping
      renderer.domElement.addEventListener('webglcontextlost',lose)
    }
    const context=canvas.getContext('2d',{alpha:kind!=='aurora'})
    if(!context)throw new Error('Canvas unavailable')
    const view={canvas,context,kind,state,ready,fallback,scene:makeScene(kind),visible:false,last:0,
      fps:kind==='aurora'?15:lowPower()?20:30,pointer:{x:0,y:0}}
    const observer=new IntersectionObserver(entries=>{view.visible=entries[0].isIntersecting;if(![...views].some(v=>v.visible))stop();else wake()})
    views.add(view);observer.observe(canvas)
    if(!listening){document.addEventListener('visibilitychange',visibility);listening=true;visibility()}
    return {pointer(x,y){view.pointer={x,y}},dispose(){
      observer.disconnect();views.delete(view);view.scene.dispose()
      if(!views.size){stop();document.removeEventListener('visibilitychange',visibility);document.documentElement.removeAttribute('data-mes-hidden');listening=false
        renderer?.domElement.removeEventListener('webglcontextlost',lose);renderer?.dispose();renderer?.forceContextLoss();renderer=null;failed=false}
    }}
  }catch(error){fallback();if(!views.size){renderer?.dispose();renderer=null}return {dispose(){},pointer(){}}}
}
