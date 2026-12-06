import * as THREE from 'three'
import { OrbitControls } from 'three/addons/controls/OrbitControls.js'

export function labelSprite(text, color = '#b9dde8', width = 2.2) {
  const canvas = document.createElement('canvas')
  canvas.width = 512; canvas.height = 112
  const ctx = canvas.getContext('2d')
  ctx.font = '500 32px "Microsoft YaHei", sans-serif'
  ctx.textAlign = 'center'; ctx.textBaseline = 'middle'
  ctx.fillStyle = 'rgba(4,18,30,.88)'; ctx.fillRect(4, 12, 504, 88)
  ctx.strokeStyle = '#24586d'; ctx.strokeRect(4, 12, 504, 88)
  ctx.fillStyle = color; ctx.fillText(text, 256, 56)
  const texture = new THREE.CanvasTexture(canvas)
  const sprite = new THREE.Sprite(new THREE.SpriteMaterial({ map: texture, transparent: true, depthWrite: false }))
  sprite.scale.set(width, width * 112 / 512, 1)
  return sprite
}

export function createRuntime(host, { cameraPosition, target = [0, 0, 0], minDistance = 5, maxDistance = 18, onSelect, onError }) {
  const renderer = new THREE.WebGLRenderer({ antialias: true, alpha: true, powerPreference: 'high-performance' })
  renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 1.5))
  renderer.setClearColor(0x000000, 0)
  renderer.outputColorSpace = THREE.SRGBColorSpace
  renderer.domElement.style.width = '100%'
  renderer.domElement.style.height = '100%'
  host.appendChild(renderer.domElement)
  const scene = new THREE.Scene()
  const camera = new THREE.PerspectiveCamera(35, 1, 0.1, 150)
  camera.position.fromArray(cameraPosition)
  const controls = new OrbitControls(camera, renderer.domElement)
  controls.target.fromArray(target); controls.enableDamping = true
  controls.minDistance = minDistance; controls.maxDistance = maxDistance; controls.enablePan = false
  controls.update()
  const raycaster = new THREE.Raycaster(), pointer = new THREE.Vector2()
  let down = null, frame = 0, disposed = false, inView = true, ticks = []
  const reduced = window.matchMedia('(prefers-reduced-motion: reduce)')
  let last = 0, elapsed = 0
  function pointerDown(e) { down = [e.clientX, e.clientY] }
  function pointerUp(e) {
    if (!down || Math.hypot(e.clientX - down[0], e.clientY - down[1]) > 5) return
    const rect = renderer.domElement.getBoundingClientRect()
    pointer.set((e.clientX - rect.left) / rect.width * 2 - 1, -(e.clientY - rect.top) / rect.height * 2 + 1)
    raycaster.setFromCamera(pointer, camera)
    const hit = raycaster.intersectObjects(scene.children, true).find(h => h.object.userData.selection || h.object.userData.occludesSelection)
    if (hit?.object.userData.selection) onSelect?.(hit.object.userData.selection)
    down = null
  }
  function contextLost(e) { e.preventDefault(); onError?.('3D 渲染已中断，请切换视图或重试') }
  renderer.domElement.addEventListener('pointerdown', pointerDown)
  renderer.domElement.addEventListener('pointerup', pointerUp)
  renderer.domElement.addEventListener('webglcontextlost', contextLost)
  const resize = new ResizeObserver(() => {
    // The containing artboard can be CSS-scaled. Size in its native layout units;
    // transformed screen pixels would otherwise be scaled a second time.
    const width = host.clientWidth, height = host.clientHeight
    if (width < 1 || height < 1) return
    renderer.setSize(width, height, false); camera.aspect = width / height; camera.updateProjectionMatrix()
  })
  resize.observe(host)
  const intersection = new IntersectionObserver(entries => { inView = entries[0].isIntersecting })
  intersection.observe(host)
  function draw(now) {
    if (disposed) return
    frame = requestAnimationFrame(draw)
    const delta = last ? Math.min((now - last) / 1000, 0.08) : 0
    last = now
    if (document.hidden || !inView) return
    if (!reduced.matches) elapsed += delta
    controls.update()
    ticks.forEach(tick => tick(elapsed, delta, reduced.matches))
    renderer.render(scene, camera)
  }
  frame = requestAnimationFrame(draw)
  return {
    scene, camera, renderer, controls,
    tick(fn) { ticks.push(fn) },
    reset() { camera.position.fromArray(cameraPosition); controls.target.fromArray(target); controls.update() },
    dispose() {
      disposed = true; cancelAnimationFrame(frame); resize.disconnect(); intersection.disconnect(); controls.dispose()
      renderer.domElement.removeEventListener('pointerdown', pointerDown)
      renderer.domElement.removeEventListener('pointerup', pointerUp)
      renderer.domElement.removeEventListener('webglcontextlost', contextLost)
      const geometries = new Set(), materials = new Set(), textures = new Set()
      scene.traverse(obj => {
        if (obj.geometry) geometries.add(obj.geometry)
        for (const material of [obj.material].flat().filter(Boolean)) {
          materials.add(material)
          Object.values(material).forEach(value => { if (value?.isTexture) textures.add(value) })
          Object.values(material.uniforms || {}).forEach(uniform => { if (uniform.value?.isTexture) textures.add(uniform.value) })
        }
      })
      geometries.forEach(g => g.dispose()); materials.forEach(m => m.dispose()); textures.forEach(t => t.dispose())
      ticks = []; renderer.dispose(); renderer.forceContextLoss(); renderer.domElement.remove()
    },
  }
}
