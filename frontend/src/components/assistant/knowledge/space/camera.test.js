import test from 'node:test'
import assert from 'node:assert/strict'
import { PerspectiveCamera, Vector3 } from 'three'
import { KnowledgeCamera, fittedCameraDistance } from './camera.js'

const fixture=()=>{
 const camera=new PerspectiveCamera(43,1,.5,30000),controls={target:new Vector3()}
 const motion=new KnowledgeCamera(camera,controls,()=>false)
 motion.bounds({center:[0,0,0],radius:240});motion.reset();motion.update(performance.now()+2000)
 return {camera,controls,motion}
}

test('camera fit uses real positions and aspect, keeping an elongated graph inside the viewport',()=>{
 const points=[[-400,-70,-60],[400,70,60],[-300,100,50],[300,-100,-50]],center=new Vector3(),direction=new Vector3(.62,.42,1).normalize()
 for(const aspect of [.55,1.8]){
  const camera=new PerspectiveCamera(43,aspect,.5,30000)
  camera.position.copy(direction).multiplyScalar(fittedCameraDistance(camera,center,430,points,direction))
  camera.lookAt(center);camera.updateMatrixWorld()
  const projected=points.map(p=>new Vector3(...p).project(camera))
  assert.ok(projected.every(p=>Math.abs(p.x)<.86&&Math.abs(p.y)<.86))
  assert.ok(Math.max(...projected.map(p=>Math.max(Math.abs(p.x),Math.abs(p.y))))>.65)
 }
})

test('3D zoom clamps repeated and extreme requests to the shared .25–5 range',()=>{
 const {camera,controls,motion}=fixture()
 motion.zoom(1000);motion.update(performance.now()+1000)
 assert.ok(Math.abs(motion.distance/camera.position.distanceTo(controls.target)-5)<1e-8)
 motion.zoom(.0001);motion.update(performance.now()+1000)
 assert.ok(Math.abs(motion.distance/camera.position.distanceTo(controls.target)-.25)<1e-8)
 const before=camera.position.clone();motion.zoom(NaN);motion.update(performance.now()+1000)
 assert.deepEqual(camera.position,before)
})

test('cursor anchored camera zoom preserves the anchor screen position',()=>{
 const {camera,controls,motion}=fixture()
 camera.lookAt(controls.target);camera.updateMatrixWorld()
 const anchor=new Vector3(75,35,0),before=anchor.clone().project(camera)
 motion.zoom(1.7,anchor);motion.update(performance.now()+1000)
 camera.lookAt(controls.target);camera.updateMatrixWorld()
 const after=anchor.clone().project(camera)
 assert.ok(Math.abs(before.x-after.x)<1e-8)
 assert.ok(Math.abs(before.y-after.y)<1e-8)
 assert.notDeepEqual(controls.target,new Vector3())
})

test('successive wheel requests accumulate into the pending zoom destination',()=>{
 const {camera,controls,motion}=fixture()
 for(let i=0;i<4;i++)motion.zoom(1.1)
 motion.update(performance.now()+1000)
 assert.ok(Math.abs(motion.distance/camera.position.distanceTo(controls.target)-1.1**4)<1e-8)
})
