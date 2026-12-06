import * as THREE from 'three'
import { OrbitControls } from 'three/addons/controls/OrbitControls.js'
import { neighborhood } from '../../../../utils/workbenchGraph.js'
import { communityColor, retrievalFlow } from '../graphAppearance.js'
import { graphLabelPriority, graphLabelEligible, graphLabelText, placeGraphLabels } from '../graphLabels.js'
import { nodeAmbientMotion, ambientGraphEdges, wheelZoomFactor } from '../graphMotion.js'
import { boundsOf, modeTargets, semanticPositions, filteredSemanticSpace, entrancePositions, curvePoint, viewExtentPoints } from './mapping.js'
import { KnowledgeCamera } from './camera.js'
import { solidNodeMaterial, crystalMaterial, documentMaterial, pointGeometry, pointMaterial, releaseObject } from './materials.js'
import { CurvedKnowledgeEdges } from './curvedEdges.js'
import { createKnowledgeTerrain } from './terrain.js'

export function nodeSceneRadius(node,degree,importance={},worldPerPixel=1,selected=false,clearance=Infinity){
 const base=node.type==='document'?12:node.type==='community'?19:node.type==='relation'?6.5:Math.min(15,8+Math.sqrt(degree)*1.1)
 const pixels=node.type==='document'?9:node.type==='community'?14:node.type==='relation'?5:8
 const emphasis=(selected?1.13:1)*(1+Math.min(1,importance.score||0)*.08+(importance.bridge?.06:0))
 return Math.max(.5,Math.min(Math.max(base,pixels*worldPerPixel)*emphasis,clearance))
}
export function applyNodeFloat(record,time,semantic,paused,worldPerPixel=1){
 record.position.copy(record.basePosition)
 const stopped=paused||record.selected
 const float=nodeAmbientMotion(record.node.id,time,stopped),z=nodeAmbientMotion(record.node.id+':depth',time,stopped),amplitude=worldPerPixel*(semantic?.55:1)
 record.position.x+=float.x*amplitude;record.position.y+=float.y*amplitude;record.position.z+=z.x*amplitude*.55
}

/** One renderer and one identity registry survive all knowledge-space mode transitions. */
let rendererSerial=0
export class KnowledgeSpaceScene {
 constructor(host,labelCanvas,{onSelect,onZoom,onHover,onUnsupported,reduced=()=>false}={}) {
  Object.assign(this,{host,labelCanvas,onSelect,onZoom,onHover,onUnsupported,reduced})
  this.renderer=new THREE.WebGLRenderer({antialias:true,alpha:false,powerPreference:'low-power'})
  this.renderer.setClearColor('#fafcfe');this.renderer.setPixelRatio(Math.min(devicePixelRatio||1,1.6));this.renderer.outputColorSpace=THREE.SRGBColorSpace
  this.renderer.domElement.dataset.knowledgeRenderer=String(++rendererSerial)
  host.prepend(this.renderer.domElement)
  this.scene=new THREE.Scene();this.scene.fog=new THREE.FogExp2('#fafcfe',.000045)
  this.scene.add(new THREE.HemisphereLight('#edf4ff','#9aacc3',1.25))
  const keyLight=new THREE.DirectionalLight('#ffffff',2.1);keyLight.position.set(-400,700,900);this.scene.add(keyLight)
  const fillLight=new THREE.DirectionalLight('#c9dcff',.65);fillLight.position.set(600,80,-500);this.scene.add(fillLight)
  this.camera=new THREE.PerspectiveCamera(43,1,.5,30000);this.camera.position.set(400,280,800)
  this.controls=new OrbitControls(this.camera,this.renderer.domElement);this.controls.enableDamping=true;this.controls.dampingFactor=.09;this.controls.rotateSpeed=.65;this.controls.enableZoom=false;this.controls.screenSpacePanning=true
  this.cameraMotion=new KnowledgeCamera(this.camera,this.controls,reduced)
  this.records=new Map();this.objects=[];this.batches=[];this.points=null;this.core=null;this.rings=null;this.terrain=null;this.clusterHalos=null;this.clusterLabels=[]
  this.edges=new CurvedKnowledgeEdges(this.scene);this.raycaster=new THREE.Raycaster();this.pointer=new THREE.Vector2();this.dummy=new THREE.Object3D()
  this.visible=true;this.disposed=false;this.frame=null;this.dirty=true;this.morphing=true;this.initial=true;this.hover='';this.frames=0;this.lastFrameMs=0;this.lastTime=0;this.edgeOpacity=0;this.terrainOpacity=0;this.labelsDirty=true
  this.listeners=[];this.listen(host,'pointerdown',event=>{this.down={x:event.clientX,y:event.clientY};this.cameraMotion.stop()})
  this.listen(this.renderer.domElement,'wheel',event=>this.wheel(event),{passive:false})
  this.listen(host,'pointerup',event=>this.pointerUp(event));this.listen(host,'pointermove',event=>this.pointerMove(event));this.listen(host,'pointerleave',()=>{this.hover='';this.onHover?.(null);this.applyStyle()})
  this.listen(host,'dblclick',event=>{const picked=this.pick(event);if(picked?.node.type==='community')this.onSelect?.(picked.node.id,{expand:true})})
  this.listen(document,'visibilitychange',()=>this.visibility())
  this.listen(this.renderer.domElement,'webglcontextlost',event=>{event.preventDefault();this.onUnsupported?.();this.stop()})
  this.controlStart=()=>{this.interacting=true;this.userControlled=true;this.cameraMotion.stop();this.dirty=true;this.schedule()};this.controls.addEventListener('start',this.controlStart)
  this.controlEnd=()=>{this.interacting=false};this.controls.addEventListener('end',this.controlEnd)
  this.controlChange=()=>{this.dirty=true;this.labelsDirty=true;this.onZoom?.(this.cameraMotion.zoomValue());this.schedule()};this.controls.addEventListener('change',this.controlChange)
  this.observer=new ResizeObserver(()=>this.resize());this.observer.observe(host);this.resize()
 }
 listen(target,event,handler,options){target.addEventListener(event,handler,options);this.listeners.push(()=>target.removeEventListener(event,handler,options))}
 resize(){const width=this.host.clientWidth,height=this.host.clientHeight;if(!width||!height)return;this.renderer.setSize(width,height);this.camera.aspect=width/height;this.camera.updateProjectionMatrix();if(!this.userControlled&&this.targetCount)this.cameraMotion.reset(false);this.dirty=true;this.labelsDirty=true;this.schedule()}
 setData(options){
  const previousMode=this.options?.visualMode,previousRevision=this.options?.semanticSpace?.revision
  this.options={...this.options,...options};const {graph={nodes:[],edges:[]},network={},visualMode='graph3d'}=this.options
  const semanticSpace=filteredSemanticSpace(this.options.semanticSpace);this.currentSemanticSpace=semanticSpace
  this.semantic=semanticPositions(graph,semanticSpace,visualMode)
  const targets=modeTargets(graph,network,semanticSpace,visualMode),nextIds=new Set(graph.nodes.map(node=>node.id))
  const origins=entrancePositions(graph,targets,['galaxy','landscape'].includes(visualMode)?this.semantic.clusters:network.membership||{}),enteredAt=performance.now(),newIds=new Set(graph.newNodeIds||[])
  for(const record of this.records.values()){record.wanted=false;record.present=nextIds.has(record.node.id)}
  for(const node of graph.nodes){
   const target=targets.get(node.id),existing=this.records.get(node.id)
   if(!target&&!existing)continue
   if(existing){existing.node=node;existing.present=true;existing.wanted=!!target;if(target)existing.target.fromArray(target);if(newIds.has(node.id)&&!existing.newMarked){existing.newUntil=enteredAt+3200;existing.newMarked=true}}
   else this.records.set(node.id,{node,position:new THREE.Vector3().fromArray(this.reduced()?target:origins.get(node.id)?.position||target),target:new THREE.Vector3().fromArray(target),
     enterAt:this.reduced()?0:enteredAt+(origins.get(node.id)?.delay||0),newUntil:newIds.has(node.id)?enteredAt+3200:0,newMarked:newIds.has(node.id),opacity:this.reduced()?1:0,present:true,wanted:true})
  }
  for(const record of this.records.values()){
   record.basePosition ||= record.position.clone()
   record.clearance=Infinity
   if(record.wanted)for(const other of this.records.values())if(other!==record&&other.wanted)record.clearance=Math.min(record.clearance,record.target.distanceTo(other.target)*.43-2)
  }
  // Removed authorization scopes are cleared by the controller unmount; ordinary mode omissions fade.
  this.buildNodes();this.edges.build(graph,network,this.options.trace);this.buildAmbient?.()
  if(previousRevision!==semanticSpace?.revision||semanticSpace?.densityScope||!this.terrain){if(this.terrain)releaseObject(this.terrain);this.terrain=createKnowledgeTerrain(semanticSpace);if(this.terrain)this.scene.add(this.terrain)}
  this.buildClusters()
  this.cameraMotion.preferredDirection=visualMode==='landscape'?new THREE.Vector3(.35,1.05,1):null
  const viewPoints=viewExtentPoints(targets,semanticSpace,visualMode)
  this.cameraMotion.bounds(boundsOf(new Map(viewPoints.map((point,index)=>[index,point]))),viewPoints)
  if(this.initial&&targets.size){this.cameraMotion.reset(true);this.initial=false}
  else if(targets.size&&!this.interacting&&(previousMode!==visualMode||
    ['galaxy','landscape'].includes(visualMode)&&(!this.targetCount||!this.userControlled&&previousRevision!==semanticSpace?.revision)))this.cameraMotion.reset(false)
  this.targetCount=targets.size
  this.applyStyle();this.morphing=true;this.dirty=true;this.labelsDirty=true;this.schedule()
 }
 setInteraction(values){
  const old=this.options?.trace;this.options={...this.options,...values}
  if(values.trace!==undefined&&old!==values.trace){
   this.edges.build(this.options.graph,this.options.network,values.trace)
   if(!old?.nodeIds?.length&&values.trace?.nodeIds?.length&&values.trace.source==='live'&&!this.userControlled&&!this.interacting){
    const hits=values.trace.nodeIds.map(id=>this.records.get(id)).filter(record=>record?.wanted)
    if(hits.length){const center=new THREE.Vector3();for(const hit of hits)center.add(hit.target);center.multiplyScalar(1/hits.length);this.cameraMotion.focus(center)}
   }
  }
  this.applyStyle();this.dirty=true;this.labelsDirty=true;this.schedule()
 }
 active(){
  const {trace,path,selected,depth,graph}=this.options||{},focus=this.hover||selected
  if(graph&&focus){const nearby=neighborhood(graph,focus,depth||1);if(nearby.size)return nearby}
  if(path?.length)return new Set(path)
  const searched=new Set((graph?.nodes||[]).filter(node=>graph.importance?.[node.id]?.search).map(node=>node.id))
  if(searched.size){const active=new Set(searched);for(const edge of graph.edges)if(searched.has(edge.from)||searched.has(edge.to)){active.add(edge.from);active.add(edge.to)}return active}
  return new Set(trace?.nodeIds||[])
 }
 nodeColor(node){return communityColor(this.semantic?.clusters.get(node.id)||node.communityId||this.options.network?.membership?.[node.id]||node.type)}
 buildNodes(){
  for(const object of this.objects)releaseObject(object);this.objects=[];this.batches=[]
  const entries=[...this.records.values()],types=[...new Set(entries.filter(record=>!['chunk','vector'].includes(record.node.type)).map(record=>record.node.type))]
  for(const type of types){
   const records=entries.filter(record=>record.node.type===type)
   const geometry=type==='document'?new THREE.BoxGeometry(1.10,1.42,.075):type==='relation'?new THREE.OctahedronGeometry(1,1):new THREE.IcosahedronGeometry(1,2)
   geometry.setAttribute('aOpacity',new THREE.InstancedBufferAttribute(new Float32Array(records.length),1))
   const mesh=new THREE.InstancedMesh(geometry,type==='document'?documentMaterial():solidNodeMaterial(),records.length)
   records.forEach((record,index)=>mesh.setColorAt(index,new THREE.Color(this.nodeColor(record.node))))
   mesh.userData.records=records;mesh.frustumCulled=false;mesh.renderOrder=2;this.scene.add(mesh);this.objects.push(mesh);this.batches.push(mesh)
  }
  const chunks=entries.filter(record=>['chunk','vector'].includes(record.node.type))
  this.points=new THREE.Points(pointGeometry(chunks),pointMaterial());this.points.userData.records=chunks;this.points.frustumCulled=false;this.points.renderOrder=3;this.scene.add(this.points);this.objects.push(this.points)
  const hubs=entries.filter(record=>record.newMarked||record.node.type==='community'||record.node.type==='entity'&&(this.options.network?.degrees?.[record.node.id]||0)>=2)
  this.core=new THREE.Points(pointGeometry(hubs),pointMaterial({halo:true}));this.core.userData.records=hubs;this.core.frustumCulled=false;this.core.renderOrder=2;this.scene.add(this.core);this.objects.push(this.core)
  const ringRecords=hubs.slice(0,64),geometry=new THREE.TorusGeometry(1.55,.015,3,48)
  geometry.setAttribute('aOpacity',new THREE.InstancedBufferAttribute(new Float32Array(ringRecords.length),1))
  this.rings=new THREE.InstancedMesh(geometry,crystalMaterial(),ringRecords.length);ringRecords.forEach((record,index)=>this.rings.setColorAt(index,new THREE.Color(this.nodeColor(record.node))))
  this.rings.userData.records=ringRecords;this.rings.frustumCulled=false;this.scene.add(this.rings);this.objects.push(this.rings)
 }
 buildAmbient(){
  if(this.ambientPoints)releaseObject(this.ambientPoints)
  const graph=this.options.graph
  this.ambientEdges=ambientGraphEdges(graph.nodes,graph.edges,8)
  this.ambientPoints=new THREE.Points(pointGeometry(this.ambientEdges),pointMaterial())
  this.ambientPoints.userData.decorative=true;this.ambientPoints.frustumCulled=false;this.ambientPoints.renderOrder=1;this.scene.add(this.ambientPoints)
 }
 updateAmbient(time,idle){
  if(!this.ambientPoints)return
  this.ambientPoints.visible=idle&&this.edgeOpacity>.1&&!retrievalFlow(this.options.trace).active
  if(!this.ambientPoints.visible)return
  const attributes=this.ambientPoints.geometry.attributes,color=new THREE.Color('#a9bfd0')
  this.ambientEdges.forEach((edge,index)=>{
   const from=this.records.get(edge.from),to=this.records.get(edge.to)
   if(!from?.wanted||!to?.wanted){attributes.aOpacity.array[index]=0;return}
   const focus=this.hover||this.options.selected,inspected=focus&&(edge.from===focus||edge.to===focus)
   const t=(time*.000055+index*.173)%1
   attributes.position.array.set(curvePoint(from.position.toArray(),to.position.toArray(),t),index*3)
   color.toArray(attributes.color.array,index*3);attributes.aSize.array[index]=inspected?3.5:2.5;attributes.aHot.array[index]=0
   attributes.aOpacity.array[index]=(inspected ? .5 : focus ? .08 : .25)*this.edgeOpacity*Math.min(from.opacity,to.opacity)
  })
  for(const attribute of Object.values(attributes))attribute.needsUpdate=true
  this.ambientPoints.material.uniforms.time.value=time
  this.ambientPoints.material.uniforms.motion.value=0
  this.ambientPoints.material.uniforms.pixelRatio.value=this.renderer.getPixelRatio()
 }
 buildClusters(){
  if(this.clusterHalos)releaseObject(this.clusterHalos);this.clusterLabels=[]
  const allSpace=this.currentSemanticSpace
  const full=semanticPositions({nodes:(allSpace?.points||[]).map(point=>({id:point.id,type:'chunk'}))},allSpace,this.options.visualMode)
  const clusters=new Map(),points=full.positions
  for(const [id,clusterId]of full.clusters){const point=points.get(id);if(!point)continue;if(!clusters.has(clusterId))clusters.set(clusterId,[]);clusters.get(clusterId).push(point)}
  const metadata=new Map((this.options.semanticSpace?.clusters||[]).map(cluster=>[String(cluster.id),cluster]))
  for(const [id,points]of clusters){const bounds=boundsOf(new Map(points.map((point,index)=>[index,point])));this.clusterLabels.push({id,position:new THREE.Vector3().fromArray(bounds.center),radius:bounds.radius,label:metadata.get(id)?.label||'',count:points.length})}
  this.clusterHalos=new THREE.Points(pointGeometry(this.clusterLabels),pointMaterial({halo:true}));this.clusterHalos.frustumCulled=false;this.clusterHalos.renderOrder=0;this.scene.add(this.clusterHalos)
  const attributes=this.clusterHalos.geometry.attributes,color=new THREE.Color()
  this.clusterLabels.forEach((cluster,index)=>{cluster.position.toArray(attributes.position.array,index*3);color.set(communityColor(cluster.id)).toArray(attributes.color.array,index*3);attributes.aSize.array[index]=Math.min(260,Math.max(110,cluster.radius*1.2));attributes.aOpacity.array[index]=.85;attributes.aHot.array[index]=1})
 }
 applyStyle(){
  if(!this.options)return
  this.activeNodes=this.active();const active=this.activeNodes,selected=this.options.selected
  for(const record of this.records.values()){record.hot=active.has(record.node.id);record.selected=record.node.id===selected||record.node.id===this.hover;record.emphasis=active.size&&!record.hot?.19:1}
  for(const batch of this.batches)batch.userData.records.forEach((record,index)=>{const color=new THREE.Color(this.nodeColor(record.node));if(active.size&&!record.hot)color.lerp(new THREE.Color('#e0e8f1'),.72);batch.setColorAt(index,color)})
  for(const batch of this.batches)if(batch.instanceColor)batch.instanceColor.needsUpdate=true
  const searched=this.options.graph.nodes.some(node=>this.options.graph.importance?.[node.id]?.search)
  this.edges.style(active,this.options.trace,this.options.visualMode,!!(this.hover||this.options.selected||this.options.path?.length||searched));this.dirty=true;this.schedule()
 }
 radius(record){
  const degree=this.options.network?.degrees?.[record.node.id]||0,type=record.node.type
  const screenScale=2*this.camera.position.distanceTo(record.position)*Math.tan(this.camera.fov*Math.PI/360)/Math.max(1,this.host.clientHeight)
  return nodeSceneRadius(record.node,degree,this.options.graph.importance?.[record.node.id],screenScale,record.selected,record.clearance)
 }
 updateNodes(time,dt){
  let moving=false;const factor=this.reduced()?1:1-Math.exp(-dt/210),semantic=['galaxy','landscape'].includes(this.options.visualMode),ambient=!this.reduced()&&!this.interacting
  for(const record of this.records.values()){
   if(!this.reduced()&&record.enterAt>time){moving=true;continue}
   const nextOpacity=record.wanted?1:0
   if(record.basePosition.distanceToSquared(record.target)>.02||Math.abs(record.opacity-nextOpacity)>.002){record.basePosition.lerp(record.target,factor);record.opacity+=(nextOpacity-record.opacity)*factor;moving=true}else{record.basePosition.copy(record.target);record.opacity=nextOpacity}
   const worldPerPixel=2*this.camera.position.distanceTo(record.basePosition)*Math.tan(this.camera.fov*Math.PI/360)/Math.max(1,this.host.clientHeight)
   applyNodeFloat(record,time,semantic,!ambient||record.node.id===this.hover,worldPerPixel)
   record.newHot=record.newUntil>time
  }
  const update=moving||this.dirty||ambient
  if(update){
   for(const batch of this.batches){batch.userData.records.forEach((record,index)=>{
    this.dummy.position.copy(record.position);this.dummy.scale.setScalar(this.radius(record));this.dummy.rotation.set(0,record.node.type==='document'?-.15:0,record.node.type==='relation'?.38:0);this.dummy.updateMatrix();batch.setMatrixAt(index,this.dummy.matrix)
    batch.geometry.attributes.aOpacity.array[index]=record.opacity*record.emphasis
   });batch.instanceMatrix.needsUpdate=true;batch.geometry.attributes.aOpacity.needsUpdate=true}
   this.updatePoints(this.points,semantic?7:5.8,time)
   this.updatePoints(this.core,50,time)
  }
  this.points.material.uniforms.time.value=time;this.core.material.uniforms.time.value=time
  this.points.material.uniforms.motion.value=this.reduced()?0:1;this.core.material.uniforms.motion.value=this.reduced()?0:1
  this.points.material.uniforms.pixelRatio.value=this.renderer.getPixelRatio();this.core.material.uniforms.pixelRatio.value=this.renderer.getPixelRatio()
  const orbit=ambient&&!semantic
  if(update||orbit){this.rings.userData.records.forEach((record,index)=>{
   this.dummy.position.copy(record.position);this.dummy.scale.setScalar(this.radius(record));this.dummy.rotation.set(.75,index%3*.4+(orbit?time*.00008:0),.35);this.dummy.updateMatrix();this.rings.setMatrixAt(index,this.dummy.matrix)
   this.rings.geometry.attributes.aOpacity.array[index]=record.opacity*record.emphasis*.40
  });this.rings.instanceMatrix.needsUpdate=true;this.rings.geometry.attributes.aOpacity.needsUpdate=true}
  const desiredEdge=semantic?0:1,desiredTerrain=this.options.visualMode==='landscape'&&this.terrain?1:0
  this.edgeOpacity+=(desiredEdge-this.edgeOpacity)*factor;this.terrainOpacity+=(desiredTerrain-this.terrainOpacity)*factor
  if(Math.abs(desiredEdge-this.edgeOpacity)>.002||Math.abs(desiredTerrain-this.terrainOpacity)>.002)moving=true
  if(this.terrain){this.terrain.visible=this.terrainOpacity>.002;this.terrain.material.uniforms.reveal.value=this.terrainOpacity}
  if(this.clusterHalos){this.clusterHalos.visible=semantic;this.clusterHalos.material.uniforms.time.value=time;this.clusterHalos.material.uniforms.motion.value=this.reduced()?0:1;this.clusterHalos.material.uniforms.opacity.value=this.options.visualMode==='galaxy'?.7:.20}
  this.edges.update(this.records,time,this.edgeOpacity,this.options.trace,this.reduced(),update)
  this.updateAmbient?.(time,ambient&&!moving)
  if(ambient)this.labelsDirty=true
  return moving
 }
 updatePoints(points,size,time){
  const attributes=points.geometry.attributes,color=new THREE.Color(),distance=this.camera.position.distanceTo(this.controls.target),far=distance>this.cameraMotion.radius*3.4
  points.userData.records.forEach((record,index)=>{record.position.toArray(attributes.position.array,index*3);color.set(this.nodeColor(record.node)).toArray(attributes.color.array,index*3)
   const weight=far&&!record.hot&&this.options.visualMode==='graph3d'?.38:1
   const fresh=record.newHot?1.15:1
   attributes.aSize.array[index]=size*(record.selected?1.7:record.hot?1.38:1)*fresh;attributes.aHot.array[index]=record.hot||record.newHot?1:0;attributes.aOpacity.array[index]=record.opacity*record.emphasis*weight
  });for(const attribute of Object.values(attributes))attribute.needsUpdate=true;points.material.uniforms.time.value=time
 }
 drawLabels(){
  const canvas=this.labelCanvas,ctx=canvas.getContext('2d'),width=this.host.clientWidth,height=this.host.clientHeight,ratio=Math.min(devicePixelRatio||1,1.5)
  if(canvas.width!==Math.round(width*ratio)||canvas.height!==Math.round(height*ratio)){canvas.width=Math.round(width*ratio);canvas.height=Math.round(height*ratio)}
  ctx.setTransform(ratio,0,0,ratio,0,0);ctx.clearRect(0,0,width,height)
  ctx.textAlign='center';ctx.textBaseline='middle';ctx.font='12px "MES Inter","Microsoft YaHei",sans-serif'
  const distance=this.camera.position.distanceTo(this.controls.target),semantic=['galaxy','landscape'].includes(this.options.visualMode),candidates=[]
  const project=(position)=>{const p=position.clone().project(this.camera);return p.z>=-1&&p.z<=1?{x:(p.x*.5+.5)*width,y:(-p.y*.5+.5)*height}:null}
  const records=[...this.records.values()].filter(record=>record.opacity>.7&&record.wanted)
  for(const record of records){
   const p=project(record.position);if(!p)continue
   const metadata=this.options.graph.importance?.[record.node.id]||{},priority=graphLabelPriority(record.node,metadata,{selected:this.options.selected,hover:this.hover,active:this.activeNodes})+(record.newHot?800:0)
   const depth=-record.position.clone().applyMatrix4(this.camera.matrixWorldInverse).z
   const radius=this.radius(record)*height/(2*Math.max(1,depth)*Math.tan(this.camera.fov*Math.PI/360))
   candidates.push({...p,id:record.node.id,radius,text:graphLabelText(record.node),priority,
    eligible:graphLabelEligible(record.node,metadata,{selected:this.options.selected,hover:this.hover})&&(record.newHot||record.selected||record.hot||priority>=2000||!semantic&&(['document','community'].includes(record.node.type)||distance<this.cameraMotion.radius*3.8&&priority>0))})
  }
  if(semantic&&distance>this.cameraMotion.radius*.7)for(const cluster of this.clusterLabels){const p=project(cluster.position);if(p)candidates.push({...p,id:'cluster:'+cluster.id,radius:0,offsets:[8,26,48,76,110],text:cluster.label,subtitle:String(cluster.count)+' 个片段',priority:5000})}
  const labels=placeGraphLabels(candidates,{width,height,measure:text=>ctx.measureText(text).width,maxLabels:Math.min(40,Math.max(14,Math.floor(width*height/14000)))})
  canvas.dataset.labelCount=String(labels.length)
  for(const label of labels){
   const x=label.x+label.width/2,y=label.y+10
   if(String(label.id).startsWith('cluster:')){const cluster=this.clusterLabels.find(item=>'cluster:'+item.id===label.id),anchor=cluster&&project(cluster.position);if(anchor&&Math.hypot(x-anchor.x,y-anchor.y)>32){ctx.beginPath();ctx.moveTo(anchor.x,anchor.y);ctx.lineTo(x,y);ctx.lineWidth=.7;ctx.strokeStyle='#7896ac77';ctx.stroke()}}
   ctx.lineWidth=4;ctx.strokeStyle='rgba(250,252,254,.94)';ctx.strokeText(label.text,x,y);ctx.fillStyle=label.priority>=2000?'#345f8e':'#617b93';ctx.fillText(label.text,x,y)
   if(label.subtitle){ctx.font='10px "MES Inter",sans-serif';ctx.fillStyle='#8b9eae';ctx.fillText(label.subtitle,x,y+16);ctx.font='12px "MES Inter","Microsoft YaHei",sans-serif'}
  }
 }
 pick(event){
  if(!this.options)return null
  const bounds=this.host.getBoundingClientRect();this.pointer.set((event.clientX-bounds.left)/bounds.width*2-1,-(event.clientY-bounds.top)/bounds.height*2+1);this.raycaster.setFromCamera(this.pointer,this.camera)
  this.raycaster.params.Points.threshold=Math.min(9,Math.max(3,this.camera.position.distanceTo(this.controls.target)/150))
  const hits=this.raycaster.intersectObjects([...this.batches,this.points].filter(Boolean),false)
  for(const hit of hits){const record=hit.object.userData.records[hit.instanceId??hit.index];if(record?.opacity>.55&&record.present&&record.wanted)return record}
  if(this.terrain?.visible&&this.terrainOpacity>.95){const hit=this.raycaster.intersectObject(this.terrain,false)[0];if(hit){let best=null,distance=Infinity;for(const record of this.records.values())if(record.wanted&&record.node.type==='chunk'){const d=(record.position.x-hit.point.x)**2+(record.position.z-hit.point.z)**2;if(d<distance){best=record;distance=d}}if(distance<2500)return best}}
  return null
 }
 pointerUp(event){if(event.button===0&&this.down&&Math.hypot(event.clientX-this.down.x,event.clientY-this.down.y)<5){const record=this.pick(event);this.onSelect?.(record?.node.id||'');if(record)this.focus(record.node.id);else this.reset()}this.down=null}
 wheel(event){
  event.preventDefault();this.userControlled=true
  const bounds=this.host.getBoundingClientRect()
  if(!bounds.width||!bounds.height)return
  this.pointer.set((event.clientX-bounds.left)/bounds.width*2-1,-(event.clientY-bounds.top)/bounds.height*2+1)
  this.camera.updateMatrixWorld();this.raycaster.setFromCamera(this.pointer,this.camera)
  const plane=new THREE.Plane().setFromNormalAndCoplanarPoint(this.camera.getWorldDirection(new THREE.Vector3()),this.controls.target)
  const anchor=this.raycaster.ray.intersectPlane(plane,new THREE.Vector3())
  this.cameraMotion.zoom(wheelZoomFactor(event.deltaY,event.deltaMode),anchor||undefined);this.dirty=true;this.labelsDirty=true;this.schedule()
 }
 pointerMove(event){if(event.buttons||!this.options)return;const record=this.pick(event),id=record?.node.id||'';if(id!==this.hover){this.hover=id;this.host.style.cursor=id?'pointer':'grab';this.applyStyle();this.labelsDirty=true}const bounds=this.host.getBoundingClientRect();this.onHover?.(record?{node:record.node,x:event.clientX-bounds.left,y:event.clientY-bounds.top}:null)}
 focus(id){const record=this.records.get(id);if(!record?.wanted)return;this.cameraMotion.focus(record.target);this.dirty=true;this.schedule()}
 zoom(factor){this.cameraMotion.zoom(factor);this.dirty=true;this.schedule()}
 reset(){this.userControlled=false;this.cameraMotion.reset();this.onZoom?.(1);this.dirty=true;this.schedule()}
 setVisible(visible){this.visible=visible;this.visibility()}
 visibility(){if(document.hidden||!this.visible)this.stop();else{this.dirty=true;this.lastTime=0;this.schedule()}}
 stop(){if(this.frame)cancelAnimationFrame(this.frame);this.frame=null}
 schedule(){if(!this.frame&&!this.disposed&&!document.hidden&&this.visible)this.frame=requestAnimationFrame(time=>this.tick(time))}
 tick(time){
  this.frame=null;if(this.disposed||document.hidden||!this.visible||!this.options)return
  const interval=navigator.hardwareConcurrency<=4?45:32
  if(time-this.lastTime<Math.max(interval,Math.min(100,this.lastFrameMs*1.3))){this.schedule();return}
  const dt=Math.min(250,this.lastTime?time-this.lastTime:32);this.lastTime=time
  const started=performance.now(),cameraMoving=this.cameraMotion.update(time),controlsMoving=this.controls.update()
  const moving=this.updateNodes(time,dt),flow=retrievalFlow(this.options.trace).active
  const ambient=!this.reduced()&&(this.records.size>0||flow)
  if(this.dirty||moving||cameraMoving||controlsMoving||ambient){this.renderer.render(this.scene,this.camera);this.frames++;if(this.labelsDirty||moving||cameraMoving||controlsMoving)this.drawLabels();this.labelsDirty=false}
  this.dirty=false;this.morphing=moving;this.lastFrameMs=performance.now()-started
  if(!moving){let removed=false;for(const [id,record]of this.records)if(!record.present&&record.opacity===0){this.records.delete(id);removed=true}if(removed){this.buildNodes();this.applyStyle();this.dirty=true}}
  if(this.lastFrameMs>35&&this.renderer.getPixelRatio()>1){this.renderer.setPixelRatio(1);this.resize()}
  if(moving||cameraMoving||controlsMoving||ambient)this.schedule()
 }
 stats(){return {frames:this.frames,lastFrameMs:this.lastFrameMs,geometries:this.renderer.info.memory.geometries,textures:this.renderer.info.memory.textures,calls:this.renderer.info.render.calls,nodes:[...this.records.values()].filter(record=>record.wanted).length,mode:this.options?.visualMode,rendererId:this.renderer.domElement.dataset.knowledgeRenderer,transitioning:this.morphing,zoom:this.cameraMotion.zoomValue(),camera:{position:this.camera.position.toArray(),target:this.controls.target.toArray()},decorativeParticles:this.ambientEdges?.length||0,newNodes:[...this.records.values()].filter(record=>record.wanted&&record.newHot).length}}
 dispose(){if(this.disposed)return;this.disposed=true;this.stop();this.observer.disconnect();this.listeners.forEach(remove=>remove());this.controls.removeEventListener('start',this.controlStart);this.controls.removeEventListener('end',this.controlEnd);this.controls.removeEventListener('change',this.controlChange);this.controls.dispose();this.edges.dispose();for(const object of this.objects)releaseObject(object);if(this.ambientPoints)releaseObject(this.ambientPoints);if(this.terrain)releaseObject(this.terrain);if(this.clusterHalos)releaseObject(this.clusterHalos);this.records.clear();this.renderer.dispose();this.renderer.forceContextLoss();this.renderer.domElement.remove()}
}
