import { Vector3 } from 'three'
import { clampGraphZoom } from '../graphMotion.js'
export function fittedCameraDistance(camera,center,radius,points=[],direction=new Vector3(.62,.42,1).normalize()){
 const vertical=Math.tan(camera.fov*Math.PI/360),horizontal=vertical*Math.max(.2,camera.aspect)
 if(!points.length)return radius/Math.sin(Math.atan(Math.min(vertical,horizontal)))*1.15
 const right=new Vector3().crossVectors(new Vector3(0,1,0),direction).normalize(),up=new Vector3().crossVectors(direction,right).normalize()
 let distance=20
 for(const value of points){
  const offset=new Vector3(...value).sub(center),depth=offset.dot(direction)
  distance=Math.max(distance,Math.abs(offset.dot(right))/(horizontal*.82)+depth,Math.abs(offset.dot(up))/(vertical*.82)+depth)
 }
 return distance+Math.max(18,radius*.045)
}
export class KnowledgeCamera {
  constructor(camera,controls,reduced){this.camera=camera;this.controls=controls;this.reduced=reduced;this.motion=null;this.radius=240;this.center=new Vector3()}
  bounds(bounds,points=[]){this.center.fromArray(bounds.center);this.radius=bounds.radius;this.points=points;if(!this.distance)this.distance=fittedCameraDistance(this.camera,this.center,this.radius,this.points);this.controls.minDistance=this.distance/5;this.controls.maxDistance=this.distance/.25}
  travel(target,position,duration=900){this.motion={start:performance.now(),duration:this.reduced()?0:duration,from:this.camera.position.clone(),targetFrom:this.controls.target.clone(),to:position.clone(),target:target.clone()}}
  reset(intro=false){
    const direction=(this.preferredDirection||new Vector3(.62,.42,1)).clone().normalize()
    const distance=fittedCameraDistance(this.camera,this.center,this.radius,this.points,direction)
    if(intro){this.camera.position.copy(this.center).addScaledVector(direction,distance*1.23);this.controls.target.copy(this.center)}
    this.travel(this.center,this.center.clone().addScaledVector(direction,distance),intro?1500:900)
    this.distance=distance
    this.controls.minDistance=distance/5;this.controls.maxDistance=distance/.25
  }
  focus(position){const direction=this.camera.position.clone().sub(this.controls.target).normalize();this.travel(position,position.clone().addScaledVector(direction,Math.max(this.distance/5,85,this.radius*.48)),850)}
  zoom(factor,anchor){
    if(!Number.isFinite(factor)||factor<=0)return false
    const pending=this.motion?.kind==='zoom'?this.motion:null
    const position=pending?.to||this.camera.position,target=pending?.target||this.controls.target
    const currentDistance=position.distanceTo(target),base=this.distance||currentDistance
    const nextDistance=base/clampGraphZoom(base/currentDistance*factor),ratio=nextDistance/currentDistance
    const pivot=anchor||target,nextTarget=target.clone().sub(pivot).multiplyScalar(ratio).add(pivot)
    const nextPosition=position.clone().sub(pivot).multiplyScalar(ratio).add(pivot)
    this.travel(nextTarget,nextPosition,220);this.motion.kind='zoom';return true
  }
  zoomValue(){return clampGraphZoom((this.distance||800)/this.camera.position.distanceTo(this.controls.target))}
  stop(){this.motion=null}
  update(time){
    if(!this.motion)return false
    const m=this.motion,p=m.duration?Math.min(1,(time-m.start)/m.duration):1,ease=p*p*p*(p*(p*6-15)+10)
    this.camera.position.lerpVectors(m.from,m.to,ease);this.controls.target.lerpVectors(m.targetFrom,m.target,ease)
    if(p===1)this.motion=null
    return true
  }
}
