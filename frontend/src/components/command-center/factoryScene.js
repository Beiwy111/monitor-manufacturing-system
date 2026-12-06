import * as THREE from 'three'
import { createRuntime, labelSprite } from './sceneRuntime'
import { summarizeStages } from './commandCenterModel.mjs'

export function createFactoryScene(host, data, onSelect, onError) {
  const runtime=createRuntime(host,{cameraPosition:[20,23,28],target:[0,0,0],minDistance:17,maxDistance:60,onSelect,onError})
  const {scene,controls}=runtime
  controls.maxPolarAngle=Math.PI*.47
  scene.add(new THREE.HemisphereLight(0xbfeafc,0x092532,3))
  const key=new THREE.DirectionalLight(0xc2e9ff,4);key.position.set(-8,15,8);scene.add(key)
  const fill=new THREE.PointLight(0x23b9da,55,40);fill.position.set(9,6,-5);scene.add(fill)
  const materials={
    floor:new THREE.MeshStandardMaterial({color:0x122a3b,metalness:.55,roughness:.6}),
    wall:new THREE.MeshStandardMaterial({color:0x344f61,metalness:.4,roughness:.6}),
    metal:new THREE.MeshStandardMaterial({color:0x7896a7,metalness:.65,roughness:.3}),
    dark:new THREE.MeshStandardMaterial({color:0x152937,metalness:.5,roughness:.55}),
    teal:new THREE.MeshStandardMaterial({color:0x307b8e,metalness:.45,roughness:.4}),
    screen:new THREE.MeshBasicMaterial({color:0x53c9e3}),
    pcb:new THREE.MeshStandardMaterial({color:0x196859,metalness:.3,roughness:.6}),
    amber:new THREE.MeshBasicMaterial({color:0xf5c384}),
    idle:new THREE.MeshBasicMaterial({color:0x4e7083}),
    running:new THREE.MeshBasicMaterial({color:0x66e4c3}),
    fault:new THREE.MeshBasicMaterial({color:0xff8c72}),
    carton:new THREE.MeshStandardMaterial({color:0x988668,roughness:.95}),
  }
  const boxGeometry=new THREE.BoxGeometry(1,1,1)
  function box(group,x,y,z,w,h,d,material='metal') {
    const mesh=new THREE.Mesh(boxGeometry,materials[material]);mesh.position.set(x,y,z);mesh.scale.set(w,h,d);group.add(mesh);return mesh
  }
  function monitor(group,x,y,z,scale=1) {
    box(group,x,y,z,scale*.58,scale*.35,scale*.06,'dark')
    box(group,x,y,z+scale*.034,scale*.52,scale*.29,scale*.008,'screen')
    box(group,x,y-scale*.22,z,scale*.06,scale*.18,scale*.06)
    box(group,x,y-scale*.31,z+.03,scale*.28,scale*.025,scale*.15)
  }
  function belt(group,x,z,length=2.8,width=.52) {
    box(group,x,.5,z,length,.18,width,'dark')
    box(group,x,.61,z-width/2,length,.05,.04,'teal');box(group,x,.61,z+width/2,length,.05,.04,'teal')
    for(let i=-length/2+.15;i<length/2;i+=.23)box(group,x+i,.602,z,.035,.018,width-.06,'metal')
    for(const dx of [-length*.36,length*.36])box(group,x+dx,.23,z,.08,.46,width*.85,'metal')
  }
  const plant=new THREE.Group();scene.add(plant)
  box(plant,0,-.25,0,21,.5,13,'floor')
  const edge=new THREE.LineSegments(new THREE.EdgesGeometry(new THREE.BoxGeometry(21,.52,13)),new THREE.LineBasicMaterial({color:0x3b849a,transparent:true,opacity:.7}));edge.position.y=-.24;plant.add(edge)
  const grid=new THREE.GridHelper(20,40,0x2a5266,0x1a394e);grid.position.y=.015;grid.scale.z=.63;plant.add(grid)
  // Roofless shell keeps the line internals visible.
  box(plant,0,.65,-6.35,20.9,1.4,.15,'wall');box(plant,-10.35,.65,0,.15,1.4,12.8,'wall')
  for(let x=-9.5;x<=9.5;x+=3.8)box(plant,x,1.8,-6.3,.16,3.6,.2,'metal')
  box(plant,0,3.55,-6.3,20,.12,.18,'teal')
  const title=labelSprite('晶程 · 显示器制造中心','#b4e3ef',5.5);title.position.set(0,3.1,-6.22);plant.add(title)
  // ESD walkways and inbound/outbound lanes are architectural illustrations.
  for(const x of [-5.05,.05,5.15])box(plant,x,.025,0,.055,.01,11,'amber')
  const stages=summarizeStages(data.workshops)
  const movers=[]
  stages.forEach((stage,index)=>{
    const x=(index%4)*5.1-7.65,z=index<4?-2.65:2.65
    const zone=new THREE.Group();zone.position.set(x,0,z);plant.add(zone)
    const status=stage.fault?'fault':stage.running?'running':'idle'
    box(zone,0,.04,0,4.65,.07,4.3,'floor')
    const border=new THREE.LineSegments(new THREE.EdgesGeometry(new THREE.BoxGeometry(4.65,.08,4.3)),new THREE.LineBasicMaterial({color:stage.fault?0xb67b65:0x2b8294,transparent:true,opacity:.65}));border.position.y=.06;zone.add(border)
    const label=labelSprite(`${String(index+1).padStart(2,'0')}  ${stage.name}`, '#bdebf4',2.8);label.position.set(0,2.85,0);label.userData.selection={type:'stage',key:stage.key};zone.add(label)
    stage.workshops.forEach((ws,row)=>{
      const localZ=-1.3+row*1.25, group=new THREE.Group();zone.add(group)
      belt(group,0,localZ,3.7,.5)
      for(const side of [-1,1]) {
        const px=side*1.32
        box(group,px,.77,localZ-.57,.7,.1,.45,'metal')
        box(group,px,.43,localZ-.57,.08,.75,.35,'teal')
        const bench=new THREE.Group();bench.position.set(px,1.07,localZ-.57);group.add(bench)
        if(index<=2) {
          box(bench,0,-.2,0,.4,.025,.26,'pcb')
          for(let j=0;j<3;j++)box(bench,-.13+j*.13,-.16,0,.07,.04,.08,'dark')
          box(bench,.21,.1,0,.07,.6,.07,'teal');box(bench,.05,.35,0,.4,.05,.07,'metal')
          box(bench,-.12,.2,0,.04,.28,.04,'metal')
        } else if(index<=4) {
          box(bench,0,-.12,0,.58,.04,.36,'screen')
          box(bench,0,.3,0,.66,.08,.45,'teal')
          box(bench,-.28,.05,0,.035,.5,.035,'metal');box(bench,.28,.05,0,.035,.5,.035,'metal')
        } else monitor(bench,0,0,0,.8)
      }
      // Workshop signal and moving pallets are driven only by the real snapshot.
      box(group,1.95,1.02,localZ,.035,.9,.035,'metal')
      box(group,1.95,1.52,localZ,.11,.17,.11,ws.fault?'fault':ws.isRunning?'running':'idle')
      const name=labelSprite(ws.name?.replace(stage.name,'') || `${row+1}车间`, '#7faebf',1.15);name.position.set(-1.3,.25,localZ+.43);group.add(name)
      const hit=box(group,0,.8,localZ,4,1.45,1.1,'dark');hit.material=new THREE.MeshBasicMaterial({transparent:true,opacity:0,depthWrite:false});hit.userData.selection={type:'workshop',key:ws.key}
      for(let p=0;p<3;p++){
        const pallet=new THREE.Group();group.add(pallet)
        if(index<3)box(pallet,0,0,0,.35,.025,.22,'pcb')
        else if(index<5)box(pallet,0,0,0,.48,.03,.3,'screen')
        else monitor(pallet,0,.16,0,.68)
        pallet.position.set(-1.5+p*1.1,.67,localZ)
        if(ws.isRunning && !ws.fault)movers.push({pallet,z:localZ,offset:p/3})
      }
    })
    const number=labelSprite(`${stage.workshops.length} 车间 · 运行 ${stage.running} 台`,status==='fault'?'#f3bc9d':'#7fb4c4',2.4);number.position.set(0,.22,2.05);zone.add(number)
  })
  // Final inspection, aging racks and packing beyond the existing eight assembly stages.
  for(let i=0;i<3;i++) {
    const rack=new THREE.Group();rack.position.set(5.1+i*1.55,0,-5.35);plant.add(rack)
    for(const x of [-.5,.5])box(rack,x,.9,0,.06,1.8,.55,'metal')
    for(let y=.3;y<1.8;y+=.55){box(rack,0,y,0,1.1,.05,.62,'metal');for(let m=-1;m<=1;m++)monitor(rack,m*.33,y+.24,0,.4)}
  }
  for(let i=0;i<5;i++)box(plant,-8.9+i*.9,.34,-5.35,.65,.65,.65,'carton')
  const aging=labelSprite('老化 / 终检 / 包装 · 布局示意','#a9b6b5',4.1);aging.position.set(5,2.25,-5.35);plant.add(aging)
  const inbound=labelSprite('来料 / 备料区','#a9b6b5',2.6);inbound.position.set(-7,1.35,-5.35);plant.add(inbound)
  // Directional material transport is decorative, while product motion follows line activity.
  for(let i=0;i<12;i++)box(plant,-9.6+i*1.75,.035,.05,.55,.015,.025,'teal')
  runtime.tick(t=>{movers.forEach(({pallet,offset})=>{pallet.position.x=((t*.16+offset)%1)*3.2-1.6})})
  return runtime
}
