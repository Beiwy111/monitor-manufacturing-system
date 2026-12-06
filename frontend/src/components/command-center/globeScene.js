import * as THREE from 'three'
import { buildConnections } from './commandCenterModel.mjs'
import { BusinessFlightCurve, flightCycle, flightProgress, flightTailSample, FLIGHT_STYLE } from './flightMotion.mjs'

// Orthographic composition and terrain shaders adapted from three-screen-lab (MIT).
// Copyright (c) 2026 yinweinidongle and VIZ / LAB contributors.
// See public/command-center/LICENSE-three-screen-lab.txt and ATTRIBUTION.md.
const WIDTH = 2160, HEIGHT = 1200
const R = 570, MAP_R = 650, CENTER_X = 1600, CENTER_Y = 350
const INITIAL = { longitude: 110, latitude: 15, zoom: 1 }
const VERTEX = `varying vec2 vUv;varying vec3 vNormal;
  void main(){vUv=uv;vNormal=normalize(normalMatrix*normal);
  gl_Position=projectionMatrix*modelViewMatrix*vec4(position,1.);}`

function geo(longitude, latitude, radius = R) {
  const a = longitude * Math.PI / 180, b = latitude * Math.PI / 180
  return new THREE.Vector3(radius * Math.cos(b) * Math.cos(a), radius * Math.sin(b), -radius * Math.cos(b) * Math.sin(a))
}

function openRing(ring) {
  const points = ring.map(point => new THREE.Vector2(+point[0], +point[1]))
  if (points.length > 1 && points[0].equals(points.at(-1))) points.pop()
  return points
}

function provinceGeometry(polygon) {
  const [contour, ...holes] = polygon.map(openRing).filter(ring => ring.length >= 3)
  if (!contour) return null
  if (!THREE.ShapeUtils.isClockWise(contour)) contour.reverse()
  holes.forEach(ring => { if (THREE.ShapeUtils.isClockWise(ring)) ring.reverse() })
  const flat = contour.concat(...holes)
  const triangles = THREE.ShapeUtils.triangulateShape(contour, holes)
  const positions = [], normals = [], uvs = [], sides = [], colors = []
  triangles.forEach(face => face.forEach(index => {
    const point = flat[index], v = geo(point.x, point.y, MAP_R), n = v.clone().normalize()
    positions.push(v.x, v.y, v.z)
    normals.push(n.x, n.y, n.z)
    uvs.push((point.x + 180) / 360, (point.y + 90) / 180)
  }))
  const extruded = Math.abs(THREE.ShapeUtils.area(contour)) > .15
  for (const ring of [contour, ...holes]) {
    for (let i = 0; i < ring.length; i++) {
      const a = ring[i], b = ring[(i + 1) % ring.length]
      const topA = geo(a.x, a.y, MAP_R), topB = geo(b.x, b.y, MAP_R)
      const bottomA = geo(a.x, a.y, MAP_R - (extruded ? 13 : 0)), bottomB = geo(b.x, b.y, MAP_R - (extruded ? 13 : 0))
      bottomA.y -= extruded ? 9 : 0
      bottomB.y -= extruded ? 9 : 0
      ;[topA, bottomA, topB, topB, bottomA, bottomB].forEach((point, j) => {
        sides.push(point.x, point.y, point.z)
        colors.push(...(j === 0 || j === 2 || j === 3 ? [.35, .55, .7] : [.055, .12, .19]))
      })
    }
  }
  const top = new THREE.BufferGeometry(), side = new THREE.BufferGeometry()
  top.setAttribute('position', new THREE.Float32BufferAttribute(positions, 3))
  top.setAttribute('normal', new THREE.Float32BufferAttribute(normals, 3))
  top.setAttribute('uv', new THREE.Float32BufferAttribute(uvs, 2))
  side.setAttribute('position', new THREE.Float32BufferAttribute(sides, 3))
  side.setAttribute('color', new THREE.Float32BufferAttribute(colors, 3))
  side.computeVertexNormals()
  return { top, side }
}

// Shared DataV province edges cancel, leaving the national outline in exactly
// the same coordinate system as the province mesh (including Taiwan and Hainan).
function nationalRings(polygons) {
  const edges = new Map(), adjacency = new Map()
  const key = point => `${point[0].toFixed(5)},${point[1].toFixed(5)}`
  for (const polygon of polygons) {
    const ring = polygon[0]
    for (let i = 1; i < ring.length; i++) {
      const a = ring[i - 1], b = ring[i], ka = key(a), kb = key(b)
      if (ka === kb) continue
      const id = ka < kb ? `${ka}|${kb}` : `${kb}|${ka}`
      if (edges.has(id)) edges.get(id).count++
      else edges.set(id, { a, b, ka, kb, count: 1, used: false })
    }
  }
  for (const edge of edges.values()) {
    if (edge.count !== 1) continue
    for (const vertex of [edge.ka, edge.kb]) {
      if (!adjacency.has(vertex)) adjacency.set(vertex, [])
      adjacency.get(vertex).push(edge)
    }
  }
  const rings = []
  for (const first of edges.values()) {
    if (first.count !== 1 || first.used) continue
    first.used = true
    const points = [first.a, first.b]
    let current = first.kb
    while (current !== first.ka) {
      const edge = adjacency.get(current)?.find(item => !item.used)
      if (!edge) break
      edge.used = true
      const forwards = edge.ka === current
      points.push(forwards ? edge.b : edge.a)
      current = forwards ? edge.kb : edge.ka
    }
    if (points.length >= 8) rings.push({ points, closed: current === first.ka })
  }
  return rings
}

export function createGlobeScene(host, data, onSelect, onError) {
  const renderer = new THREE.WebGLRenderer({ alpha: true, antialias: true, powerPreference: 'high-performance' })
  renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 1.5))
  renderer.setSize(WIDTH, HEIGHT, false)
  renderer.setClearColor(0x000000, 0)
  renderer.outputColorSpace = THREE.SRGBColorSpace
  const canvas = renderer.domElement
  canvas.style.cssText = 'display:block;width:100%;height:100%;touch-action:none;outline:none'
  canvas.setAttribute('aria-label', '可拖动缩放的中国业务分布地球，点击城市查看关联订单')
  canvas.setAttribute('role', 'img')
  canvas.dataset.renderer = 'webgl'
  host.appendChild(canvas)

  const scene = new THREE.Scene()
  const camera = new THREE.OrthographicCamera(0, WIDTH, HEIGHT, 0, .1, 6000)
  camera.position.set(0, 0, 3000)
  camera.lookAt(0, 0, 0)
  const earthGroup = new THREE.Group(), atmosphere = new THREE.Group(), orbitGroup = new THREE.Group()
  for (const group of [earthGroup, atmosphere, orbitGroup]) {
    group.position.set(CENTER_X, CENTER_Y, 0)
    scene.add(group)
  }
  const view = { ...INITIAL }, target = { ...INITIAL }
  const reduced = window.matchMedia('(prefers-reduced-motion: reduce)')
  let disposed = false, inView = true, contextLost = false, userPaused = false, dirty = true, frame = 0, elapsed = 0, last = 0, drag = null
  const textures = new Set(), loader = new THREE.TextureLoader()
  host.dataset.renderer = 'webgl'
  host.dataset.textureReady = 'false'
  host.dataset.projection = 'orthographic'
  host.dataset.globeLayout = 'population-reference'
  host.dataset.globeRadius = String(R)
  host.dataset.globeCenterX = String(CENTER_X)
  host.dataset.globeCenterY = String(HEIGHT - CENTER_Y)
  let pendingTextures = 3
  const texture = path => {
    const result = loader.load(path, () => {
      if (disposed) return
      host.dataset.textureReady = String(--pendingTextures === 0)
      invalidate()
    }, undefined, () => {
      if (disposed) return
      host.dataset.textureError = 'true'
      onError?.('地球纹理加载失败，请重试或切换中国地图')
    })
    result.colorSpace = THREE.NoColorSpace
    result.anisotropy = Math.min(8, renderer.capabilities.getMaxAnisotropy())
    textures.add(result)
    return result
  }
  const day = texture('/command-center/population-earth-day.webp')
  const night = texture('/command-center/population-earth-night.webp')
  const normal = texture('/command-center/population-earth-normal.webp')
  const globe = new THREE.Mesh(new THREE.SphereGeometry(R, 160, 112), new THREE.ShaderMaterial({
    uniforms: { dayMap: { value: day }, nightMap: { value: night }, normalMap: { value: normal } },
    vertexShader: VERTEX,
    fragmentShader: `uniform sampler2D dayMap;uniform sampler2D nightMap;uniform sampler2D normalMap;
      varying vec2 vUv;varying vec3 vNormal;
      void main(){vec3 albedo=texture2D(dayMap,vUv).rgb;vec3 cities=texture2D(nightMap,vUv).rgb;vec3 detail=texture2D(normalMap,vUv).rgb;
      float lum=dot(albedo,vec3(.299,.587,.114));float city=dot(cities,vec3(.3,.5,.2));
      float light=max(dot(normalize(vNormal),normalize(vec3(-.55,.65,1.))),0.);float terrain=(detail.r-.5)*.18+(detail.g-.5)*.15;
      vec3 base=mix(vec3(.012,.025,.043),vec3(.15,.22,.29),smoothstep(.025,.68,lum));base*=.38+light*.82+terrain;
      float rim=pow(1.-max(dot(normalize(vNormal),vec3(0.,0.,1.)),0.),4.);
      base+=vec3(.10,.33,.46)*rim*.26;base+=vec3(.20,.52,.69)*pow(city,1.3)*.38;gl_FragColor=vec4(base,1.);}`,
  }))
  earthGroup.add(globe)

  atmosphere.add(new THREE.Mesh(new THREE.SphereGeometry(R + 3, 128, 96), new THREE.ShaderMaterial({
    uniforms: { color: { value: new THREE.Color('#c4e8ff') } },
    vertexShader: VERTEX,
    fragmentShader: `uniform vec3 color;varying vec3 vNormal;void main(){float edge=pow(1.-abs(dot(normalize(vNormal),vec3(0.,0.,1.))),5.6);gl_FragColor=vec4(color,edge*.66);}`,
    transparent: true, blending: THREE.AdditiveBlending, depthWrite: false,
  })))
  const halo = new THREE.Mesh(new THREE.PlaneGeometry(1320, 1320), new THREE.ShaderMaterial({
    vertexShader: 'varying vec2 vUv;void main(){vUv=uv;gl_Position=projectionMatrix*modelViewMatrix*vec4(position,1.);}',
    fragmentShader: 'varying vec2 vUv;void main(){float d=length(vUv-.5)*1320.;float a=exp(-pow((d-570.)/12.,2.))*.52+exp(-pow((d-570.)/30.,2.))*.17;gl_FragColor=vec4(.48,.76,1.,a);}',
    transparent: true, depthWrite: false, depthTest: false, blending: THREE.AdditiveBlending,
  }))
  halo.position.z = 580
  atmosphere.add(halo)
  earthGroup.add(new THREE.Mesh(new THREE.SphereGeometry(744, 128, 112), new THREE.ShaderMaterial({
    vertexShader: VERTEX,
    fragmentShader: `varying vec2 vUv;varying vec3 vNormal;void main(){float stripe=pow(.5+.5*sin(vUv.y*1140.),7.);float f=pow(1.-abs(dot(normalize(vNormal),vec3(0.,0.,1.))),1.25);gl_FragColor=vec4(.35,.53,.68,stripe*(.018+f*.17));}`,
    transparent: true, depthWrite: false, blending: THREE.AdditiveBlending,
  })))
  const gridMaterial = new THREE.LineBasicMaterial({ color: 0xa6c6da, transparent: true, opacity: .055, depthWrite: false })
  for (let latitude = -60; latitude <= 75; latitude += 15) {
    const points = []
    for (let longitude = -180; longitude <= 180; longitude += 2) points.push(geo(longitude, latitude, R + 1))
    earthGroup.add(new THREE.Line(new THREE.BufferGeometry().setFromPoints(points), gridMaterial))
  }
  for (let longitude = -180; longitude < 180; longitude += 30) {
    const points = []
    for (let latitude = -88; latitude <= 88; latitude += 2) points.push(geo(longitude, latitude, R + 1))
    earthGroup.add(new THREE.Line(new THREE.BufferGeometry().setFromPoints(points), gridMaterial))
  }
  for (const [angle, tilt, opacity] of [[17, 5, .16], [-24, 60, .065]]) {
    const a = angle * Math.PI / 180, b = tilt * Math.PI / 180
    const points = Array.from({ length: 221 }, (_, i) => {
      const t = i / 220 * Math.PI * 2, x = Math.cos(t) * 920, y = Math.sin(t) * 116
      return new THREE.Vector3(x * Math.cos(a) - y * Math.sin(a), x * Math.sin(a) + y * Math.cos(a), Math.sin(t + b) * 180)
    })
    orbitGroup.add(new THREE.Line(new THREE.BufferGeometry().setFromPoints(points), new THREE.LineBasicMaterial({ color: 0xb4d6e5, transparent: true, opacity, depthWrite: false })))
  }

  const country = new THREE.Group()
  earthGroup.add(country)
  const countryMaterial = new THREE.ShaderMaterial({
    uniforms: { dayMap: { value: day }, normalMap: { value: normal } },
    vertexShader: VERTEX,
    fragmentShader: `uniform sampler2D dayMap;uniform sampler2D normalMap;varying vec2 vUv;varying vec3 vNormal;
      void main(){vec3 land=texture2D(dayMap,vUv).rgb;vec3 n=texture2D(normalMap,vUv).rgb;
      float l=dot(land,vec3(.3,.58,.12));float relief=(n.r-.5)*.6+(n.g-.5)*.3;
      float lighting=.78+max(dot(normalize(vNormal),normalize(vec3(-.4,.8,1.))),0.)*.22;
      vec3 ice=mix(vec3(.23,.43,.66),vec3(.53,.76,.96),clamp(l*.8+.24+relief,0.,1.));gl_FragColor=vec4(ice*lighting,.94);}`,
    transparent: true, side: THREE.DoubleSide, depthWrite: true,
  })
  const sideMaterial = new THREE.MeshBasicMaterial({ vertexColors: true, side: THREE.DoubleSide, transparent: true, opacity: .95 })
  const borderMaterial = new THREE.LineBasicMaterial({ color: 0xc5e6ff, transparent: true, opacity: .42, depthWrite: false })
  const polygons = []
  for (const feature of data.china?.features || []) {
    if (!feature.geometry || !feature.properties?.name) continue
    const featurePolygons = feature.geometry.type === 'MultiPolygon' ? feature.geometry.coordinates : [feature.geometry.coordinates]
    for (const polygon of featurePolygons) {
      if (!polygon[0]?.some(point => point[1] > 17.5)) continue
      const made = provinceGeometry(polygon)
      if (!made) continue
      polygons.push(polygon)
      country.add(new THREE.Mesh(made.side, sideMaterial), new THREE.Mesh(made.top, countryMaterial))
      country.add(new THREE.Line(new THREE.BufferGeometry().setFromPoints(polygon[0].map(point => geo(point[0], point[1], MAP_R + 1.3))), borderMaterial))
    }
  }
  const edgeMaterial = new THREE.MeshBasicMaterial({ color: 0xe0f2ff, transparent: true, opacity: .86 })
  const auraMaterial = new THREE.MeshBasicMaterial({ color: 0x92d0ff, transparent: true, opacity: .12, depthWrite: false, blending: THREE.AdditiveBlending })
  for (const { points, closed } of nationalRings(polygons)) {
    if (closed && Math.abs(THREE.ShapeUtils.area(openRing(points))) < .14) continue
    const vertices = (closed ? points.slice(0, -1) : points).filter((_, i) => i % 2 === 0).map(point => geo(point[0], point[1], MAP_R + 2))
    if (vertices.length < 3) continue
    const curve = new THREE.CatmullRomCurve3(vertices, closed, 'centripetal', .1)
    country.add(new THREE.Mesh(new THREE.TubeGeometry(curve, Math.min(1800, vertices.length * 2), 1.05, 4, closed), edgeMaterial))
    country.add(new THREE.Mesh(new THREE.TubeGeometry(curve, Math.min(1200, vertices.length), 3.2, 4, closed), auraMaterial))
  }

  const glowCanvas = document.createElement('canvas')
  glowCanvas.width = glowCanvas.height = 64
  const glowContext = glowCanvas.getContext('2d')
  const gradient = glowContext.createRadialGradient(32, 32, 0, 32, 32, 32)
  gradient.addColorStop(0, 'rgba(255,255,255,1)')
  gradient.addColorStop(.13, 'rgba(221,247,255,.95)')
  gradient.addColorStop(.32, 'rgba(153,220,255,.36)')
  gradient.addColorStop(1, 'rgba(100,180,255,0)')
  glowContext.fillStyle = gradient
  glowContext.fillRect(0, 0, 64, 64)
  const glowMap = new THREE.CanvasTexture(glowCanvas)
  textures.add(glowMap)
  const glow = (color, size, opacity = .75) => {
    const sprite = new THREE.Sprite(new THREE.SpriteMaterial({ map: glowMap, color, transparent: true, opacity, depthWrite: false, blending: THREE.AdditiveBlending }))
    sprite.scale.set(size, size, 1)
    return sprite
  }
  const cities = (data.cities || []).filter(city => city.longitude != null && city.latitude != null && Number.isFinite(+city.longitude) && Number.isFinite(+city.latitude))
  const cityNodes = [], picking = [], pulses = [], flights = []
  for (const city of cities) {
    const selected = city.code === data.selectedCode
    const point = geo(+city.longitude, +city.latitude, MAP_R + 5)
    const marker = glow(selected ? 0xfff1bc : 0xc9eaff, selected ? 29 : 21)
    marker.position.copy(point)
    marker.userData.selection = { type: 'city', code: city.code }
    earthGroup.add(marker)
    const hit = new THREE.Mesh(new THREE.SphereGeometry(13, 12, 8), new THREE.MeshBasicMaterial({ transparent: true, opacity: 0, depthWrite: false }))
    hit.position.copy(point)
    hit.userData.selection = marker.userData.selection
    earthGroup.add(hit)
    picking.push(hit)
    const pulse = new THREE.Mesh(new THREE.RingGeometry(5, 6, 40), new THREE.MeshBasicMaterial({ color: selected ? 0xf1d47c : 0xc5e6ff, transparent: true, opacity: .55, side: THREE.DoubleSide, depthWrite: false }))
    pulse.position.copy(point)
    pulse.quaternion.setFromUnitVectors(new THREE.Vector3(0, 0, 1), point.clone().normalize())
    earthGroup.add(pulse)
    pulses.push(pulse)
    const labelCanvas = document.createElement('canvas')
    labelCanvas.width = 384
    labelCanvas.height = 80
    const ctx = labelCanvas.getContext('2d')
    ctx.font = '500 25px "Microsoft YaHei", sans-serif'
    ctx.textAlign = 'center'
    ctx.textBaseline = 'middle'
    ctx.shadowColor = '#02101c'
    ctx.shadowBlur = 8
    ctx.fillStyle = selected ? '#fff0b9' : '#deefff'
    ctx.fillText(`${city.name || city.code} · ${city.orderCount || 0} 单`, 192, 40)
    const labelTexture = new THREE.CanvasTexture(labelCanvas)
    textures.add(labelTexture)
    const label = new THREE.Sprite(new THREE.SpriteMaterial({ map: labelTexture, transparent: true, depthWrite: false }))
    label.position.copy(geo(+city.longitude, +city.latitude + 2.2, MAP_R + 15))
    label.scale.set(174, 36, 1)
    label.visible = selected
    earthGroup.add(label)
    cityNodes.push({ hit, marker, label, selected })
  }
  const flightGroup = new THREE.Group()
  flightGroup.name = 'business-flight-routes'
  earthGroup.add(flightGroup)
  const flightGlowMaterial = new THREE.ShaderMaterial({
    vertexShader: VERTEX,
    fragmentShader: `varying vec3 vNormal;void main(){float soft=pow(abs(dot(normalize(vNormal),vec3(0.,0.,1.))),1.5);gl_FragColor=vec4(1.,.57,.10,soft*.2);}`,
    transparent: true, blending: THREE.AdditiveBlending, depthWrite: false,
  })
  const flightContrastMaterial = new THREE.MeshBasicMaterial({ color: 0x8d571a, transparent: true, opacity: .40, depthWrite: false })
  const flightCoreMaterial = new THREE.MeshBasicMaterial({ color: 0xffd267, transparent: true, opacity: .97, depthWrite: false })
  for (const [index, connection] of buildConnections(cities, data.selectedCode, data.origin).entries()) {
    const curve = new BusinessFlightCurve(connection.from, connection.to, MAP_R), cycle = flightCycle(index)
    const route = new THREE.Group()
    route.name = `business-flight-${connection.from.code}-${connection.to.code}`
    route.userData.connection = { from: connection.from.code, to: connection.to.code, ...cycle }
    route.add(
      new THREE.Mesh(new THREE.TubeGeometry(curve, 96, FLIGHT_STYLE.glowRadius, 6, false), flightGlowMaterial),
      new THREE.Mesh(new THREE.TubeGeometry(curve, 96, FLIGHT_STYLE.contrastRadius, 6, false), flightContrastMaterial),
      new THREE.Mesh(new THREE.TubeGeometry(curve, 96, FLIGHT_STYLE.coreRadius, 6, false), flightCoreMaterial),
    )
    route.children.forEach((mesh, layer) => { mesh.renderOrder = layer + 1 })
    flightGroup.add(route)
    flights.push({ curve, cycle })
  }
  // All moving packets share one GPU buffer. A fresh tail starts at the source;
  // points never wrap from the source to an unrelated location at the destination.
  const flightSampleCount = flights.length * FLIGHT_STYLE.packetsPerRoute * FLIGHT_STYLE.tailSamples
  const flightPositions = new Float32Array(flightSampleCount * 3)
  const flightStrength = new Float32Array(flightSampleCount)
  const flightHeads = new Float32Array(flightSampleCount)
  const cometGeometry = new THREE.BufferGeometry()
  cometGeometry.setAttribute('position', new THREE.BufferAttribute(flightPositions, 3).setUsage(THREE.DynamicDrawUsage))
  cometGeometry.setAttribute('strength', new THREE.BufferAttribute(flightStrength, 1).setUsage(THREE.DynamicDrawUsage))
  cometGeometry.setAttribute('head', new THREE.BufferAttribute(flightHeads, 1))
  for (let index = 0; index < flightSampleCount; index++) flightHeads[index] = index % FLIGHT_STYLE.tailSamples === 0 ? 1 : 0
  const cometMaterial = new THREE.ShaderMaterial({
    uniforms: { pixelRatio: { value: renderer.getPixelRatio() } },
    vertexShader: `attribute float strength;attribute float head;uniform float pixelRatio;varying float vStrength;varying float vHead;
      void main(){vStrength=strength;vHead=head;gl_Position=projectionMatrix*modelViewMatrix*vec4(position,1.);gl_PointSize=mix(2.+strength*11.,34.,head)*pixelRatio;}`,
    fragmentShader: `varying float vStrength;varying float vHead;void main(){
      float d=length(gl_PointCoord-.5)*2.;if(d>1.||vStrength<=0.)discard;
      float glow=exp(-d*d*5.);float core=1.-smoothstep(.08,.28,d);
      vec3 gold=mix(vec3(1.,.53,.10),vec3(1.,.83,.34),vStrength);
      vec3 color=mix(gold,vec3(1.,.99,.88),core*(.55+.45*vHead));
      gl_FragColor=vec4(color,(glow*.62+core*.38)*vStrength);}`,
    transparent: true, blending: THREE.AdditiveBlending, depthWrite: false,
  })
  const comets = new THREE.Points(cometGeometry, cometMaterial)
  comets.name = 'business-flight-comets'
  comets.renderOrder = 4
  comets.frustumCulled = false
  flightGroup.add(comets)
  const flightPoint = new THREE.Vector3()
  function updateFlights() {
    let offset = 0
    for (const { curve, cycle } of flights) {
      for (let packet = 0; packet < FLIGHT_STYLE.packetsPerRoute; packet++) {
        const progress = flightProgress(elapsed, cycle, packet)
        for (let sample = 0; sample < FLIGHT_STYLE.tailSamples; sample++, offset++) {
          const tail = flightTailSample(progress, sample)
          curve.getPoint(tail.progress, flightPoint)
          flightPositions[offset * 3] = flightPoint.x
          flightPositions[offset * 3 + 1] = flightPoint.y
          flightPositions[offset * 3 + 2] = flightPoint.z
          flightStrength[offset] = tail.strength
        }
      }
    }
    cometGeometry.attributes.position.needsUpdate = true
    cometGeometry.attributes.strength.needsUpdate = true
  }
  host.dataset.businessCityCount = String(cities.length)
  host.dataset.businessConnectionCount = String(flights.length)
  host.dataset.flightCometCount = String(flights.length * FLIGHT_STYLE.packetsPerRoute)
  const mote = glow(0xb5ecff, 16, .8)
  orbitGroup.add(mote)

  const raycaster = new THREE.Raycaster(), pointer = new THREE.Vector2(), worldPosition = new THREE.Vector3()
  const pointers = new Map()
  let pinch = null, moved = false, hover = null
  function updateView() {
    earthGroup.rotation.set(view.latitude * Math.PI / 180, (-90 - view.longitude) * Math.PI / 180, 0, 'XYZ')
    earthGroup.scale.setScalar(view.zoom)
    atmosphere.scale.setScalar(view.zoom)
    orbitGroup.scale.setScalar(view.zoom)
    host.dataset.viewLongitude = view.longitude.toFixed(2)
    host.dataset.viewLatitude = view.latitude.toFixed(2)
    host.dataset.zoom = view.zoom.toFixed(3)
    // Report the rendered sphere's actual orthographic projection for viewport QA.
    const projectedRadius = globe.geometry.parameters.radius * earthGroup.scale.x * HEIGHT / (camera.top - camera.bottom)
    host.dataset.projectedGlobeDiameter = String(projectedRadius * 2)
    host.dataset.globeBounds = [CENTER_X - projectedRadius, HEIGHT - CENTER_Y - projectedRadius, CENTER_X + projectedRadius, HEIGHT - CENTER_Y + projectedRadius].join(',')
    scene.updateMatrixWorld(true)
  }
  function pick(event) {
    const bounds = canvas.getBoundingClientRect()
    pointer.set((event.clientX - bounds.left) / bounds.width * 2 - 1, -(event.clientY - bounds.top) / bounds.height * 2 + 1)
    raycaster.setFromCamera(pointer, camera)
    const hit = raycaster.intersectObjects([...picking.filter(node => node.visible), globe], false)[0]
    return hit?.object.userData.selection ? hit.object : null
  }
  function updateLabels() {
    for (const node of cityNodes) {
      node.hit.getWorldPosition(worldPosition)
      const visible = worldPosition.z > 0
      node.hit.visible = visible
      node.marker.visible = visible
      node.label.visible = visible && (node.selected || hover === node.hit)
    }
  }
  function invalidate() {
    dirty = true
    if (!disposed && !frame && inView && !document.hidden && !contextLost) frame = requestAnimationFrame(draw)
  }
  function pointerDown(event) {
    if (event.button !== 0) return
    pointers.set(event.pointerId, { x: event.clientX, y: event.clientY })
    canvas.setPointerCapture(event.pointerId)
    if (pointers.size === 1) {
      drag = { x: event.clientX, y: event.clientY, longitude: target.longitude, latitude: target.latitude }
      moved = false
    } else if (pointers.size === 2) {
      const [a, b] = [...pointers.values()]
      pinch = { distance: Math.hypot(a.x - b.x, a.y - b.y), zoom: target.zoom }
      moved = true
    }
    host.style.cursor = 'grabbing'
  }
  function pointerMove(event) {
    if (pointers.has(event.pointerId)) {
      pointers.set(event.pointerId, { x: event.clientX, y: event.clientY })
      if (pointers.size >= 2 && pinch) {
        const [a, b] = [...pointers.values()]
        target.zoom = THREE.MathUtils.clamp(pinch.zoom * Math.hypot(a.x - b.x, a.y - b.y) / Math.max(1, pinch.distance), .74, 1.4)
      } else if (drag) {
        const rect = canvas.getBoundingClientRect()
        const dx = (event.clientX - drag.x) * WIDTH / Math.max(1, rect.width)
        const dy = (event.clientY - drag.y) * HEIGHT / Math.max(1, rect.height)
        if (Math.abs(dx) + Math.abs(dy) > 8) moved = true
        target.longitude = drag.longitude - dx * .075
        target.latitude = THREE.MathUtils.clamp(drag.latitude + dy * .075, -35, 65)
      }
      invalidate()
      return
    }
    const next = pick(event)
    if (next !== hover) {
      hover = next
      host.style.cursor = hover ? 'pointer' : 'grab'
      canvas.title = hover ? cities.find(city => city.code === hover.userData.selection.code)?.name || '' : ''
      invalidate()
    }
  }
  function pointerUp(event) {
    if (!pointers.has(event.pointerId)) return
    if (event.type === 'pointerup' && pointers.size === 1 && drag && !moved && Math.hypot(event.clientX - drag.x, event.clientY - drag.y) < 8) {
      const hit = pick(event)
      if (hit) onSelect?.(hit.userData.selection)
    }
    pointers.delete(event.pointerId)
    if (canvas.hasPointerCapture(event.pointerId)) canvas.releasePointerCapture(event.pointerId)
    pinch = null
    const remaining = [...pointers.values()][0]
    drag = remaining ? { ...remaining, longitude: target.longitude, latitude: target.latitude } : null
    host.style.cursor = remaining ? 'grabbing' : hover ? 'pointer' : 'grab'
  }
  function pointerLeave() {
    if (pointers.size || !hover) return
    hover = null
    host.style.cursor = 'grab'
    canvas.title = ''
    invalidate()
  }
  function wheel(event) {
    event.preventDefault()
    target.zoom = THREE.MathUtils.clamp(target.zoom * Math.exp(-event.deltaY * .001), .74, 1.4)
    invalidate()
  }
  function stop() {
    if (frame) cancelAnimationFrame(frame)
    frame = 0
    last = 0
    host.dataset.animationState = userPaused ? 'user-paused' : 'paused'
  }
  function visibilityChanged() {
    if (document.hidden) stop()
    else invalidate()
  }
  function contextLostEvent(event) {
    event.preventDefault()
    contextLost = true
    stop()
    host.dataset.renderer = 'context-lost'
    onError?.('3D 渲染已中断，请切换视图或重试')
  }
  function draw(now) {
    frame = 0
    if (disposed || document.hidden || !inView || contextLost) return
    // Route travel follows visible wall time even on software renderers below
    // 12.5 fps; pause/visibility changes reset `last` before rendering resumes.
    const delta = last ? Math.max(0, (now - last) / 1000) : 0
    last = now
    const animate = !userPaused && !reduced.matches
    if (animate) elapsed += delta
    const factor = reduced.matches ? 1 : .16
    let changing = false
    for (const key of ['longitude', 'latitude', 'zoom']) {
      const difference = target[key] - view[key]
      if (Math.abs(difference) > .0001) { view[key] += difference * factor; changing = true }
      else view[key] = target[key]
    }
    if (changing || dirty) { updateView(); updateLabels() }
    if (animate || dirty || changing) {
      pulses.forEach((pulse, index) => {
        const phase = (elapsed * .55 + index * .33) % 1
        pulse.scale.setScalar(1 + phase * 2.1)
        pulse.material.opacity = (1 - phase) * .55
      })
      updateFlights()
      const t = elapsed * .1
      mote.position.set(Math.cos(t) * 920, Math.sin(t) * 116, Math.sin(t + .1) * 180)
      renderer.render(scene, camera)
      dirty = false
    }
    host.dataset.animationState = userPaused ? 'user-paused' : reduced.matches ? 'reduced-motion' : 'running'
    if (animate || changing) frame = requestAnimationFrame(draw)
  }
  canvas.addEventListener('pointerdown', pointerDown)
  canvas.addEventListener('pointermove', pointerMove)
  canvas.addEventListener('pointerup', pointerUp)
  canvas.addEventListener('pointercancel', pointerUp)
  canvas.addEventListener('pointerleave', pointerLeave)
  canvas.addEventListener('wheel', wheel, { passive: false })
  canvas.addEventListener('webglcontextlost', contextLostEvent)
  document.addEventListener('visibilitychange', visibilityChanged)
  reduced.addEventListener('change', invalidate)
  const resize = new ResizeObserver(invalidate)
  resize.observe(host)
  const intersection = new IntersectionObserver(entries => {
    if (disposed) return
    inView = entries[0].isIntersecting
    if (inView) invalidate()
    else stop()
  })
  intersection.observe(host)
  updateView()
  invalidate()
  return {
    scene, camera, renderer,
    setPaused(paused) {
      if (disposed || userPaused === Boolean(paused)) return
      userPaused = Boolean(paused)
      last = 0
      host.dataset.animationState = userPaused ? 'user-paused' : reduced.matches ? 'reduced-motion' : 'running'
      invalidate()
    },
    reset() {
      Object.assign(target, INITIAL)
      hover = null
      invalidate()
    },
    dispose() {
      if (disposed) return
      disposed = true
      stop()
      resize.disconnect()
      intersection.disconnect()
      reduced.removeEventListener('change', invalidate)
      document.removeEventListener('visibilitychange', visibilityChanged)
      canvas.removeEventListener('pointerdown', pointerDown)
      canvas.removeEventListener('pointermove', pointerMove)
      canvas.removeEventListener('pointerup', pointerUp)
      canvas.removeEventListener('pointercancel', pointerUp)
      canvas.removeEventListener('pointerleave', pointerLeave)
      canvas.removeEventListener('wheel', wheel)
      canvas.removeEventListener('webglcontextlost', contextLostEvent)
      const geometries = new Set(), materials = new Set()
      scene.traverse(object => {
        if (object.geometry) geometries.add(object.geometry)
        for (const material of [object.material].flat().filter(Boolean)) materials.add(material)
      })
      geometries.forEach(geometry => geometry.dispose())
      materials.forEach(material => material.dispose())
      textures.forEach(item => item.dispose())
      renderer.dispose()
      renderer.forceContextLoss()
      canvas.remove()
      host.style.cursor = ''
      for (const key of ['renderer', 'textureReady', 'textureError', 'projection', 'globeBounds', 'projectedGlobeDiameter', 'globeLayout', 'globeRadius', 'globeCenterX', 'globeCenterY', 'viewLongitude', 'viewLatitude', 'zoom', 'businessCityCount', 'businessConnectionCount', 'flightCometCount', 'animationState']) delete host.dataset[key]
      pointers.clear()
    },
  }
}
