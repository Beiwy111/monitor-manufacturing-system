import * as THREE from 'three'
import { edgeKey, communityColor, visibleEdgeBudget, retrievalFlow } from '../graphAppearance.js'
import { curvePoint } from './mapping.js'
import { pointGeometry, pointMaterial, releaseObject } from './materials.js'

export class CurvedKnowledgeEdges {
 constructor(scene){this.scene=scene;this.edges=[];this.steps=12;this.line=null;this.flow=null}
 build(graph,network,trace){
  this.dispose();this.network=network;this.graph=graph
  this.edges=visibleEdgeBudget(graph.edges,new Set(trace?.nodeIds||[]),4500)
  const geometry=new THREE.BufferGeometry(),count=this.edges.length*this.steps*2
  geometry.setAttribute('position',new THREE.BufferAttribute(new Float32Array(count*3),3))
  geometry.setAttribute('color',new THREE.BufferAttribute(new Float32Array(count*3),3))
  geometry.setAttribute('aOpacity',new THREE.BufferAttribute(new Float32Array(count),1))
  const material=new THREE.ShaderMaterial({transparent:true,depthWrite:false,vertexColors:true,uniforms:{reveal:{value:0}},
   vertexShader:'attribute float aOpacity;varying float vOpacity;varying vec3 vTint;void main(){vOpacity=aOpacity;vTint=color;gl_Position=projectionMatrix*modelViewMatrix*vec4(position,1.);}',
   fragmentShader:'varying float vOpacity;varying vec3 vTint;uniform float reveal;void main(){gl_FragColor=vec4(vTint,vOpacity*reveal);\n#include <colorspace_fragment>\n}'})
  this.line=new THREE.LineSegments(geometry,material);this.line.frustumCulled=false;this.line.renderOrder=1;this.scene.add(this.line)
  const actual=new Set(graph.edges.filter(edge=>!edge.aggregationOnly).map(edgeKey))
  this.flowEdges=(trace?.edges||[]).filter(edge=>actual.has(edgeKey(edge))).slice(0,90)
  this.flow=new THREE.Points(pointGeometry(this.flowEdges),pointMaterial());this.flow.frustumCulled=false;this.flow.renderOrder=4;this.scene.add(this.flow)
 }
 style(active,trace,mode,explicitFocus=false){
  if(!this.line)return
  const traced=new Set((trace?.edges||[]).map(edgeKey)),a=this.line.geometry.attributes,c=new THREE.Color(),d=new THREE.Color(),mix=new THREE.Color(),pale=new THREE.Color('#b9cde5')
  this.edges.forEach((edge,index)=>{
   // Browsing emphasis is separate from the immutable receipt edge set used by flow markers.
   const hot=explicitFocus?active.has(edge.from)&&active.has(edge.to):trace?.available?traced.has(edgeKey(edge)):active.has(edge.from)&&active.has(edge.to)
   c.set(communityColor(this.network?.membership?.[edge.from]));d.set(communityColor(this.network?.membership?.[edge.to]))
   const alpha=hot?.88:active.size?.075:edge.aggregationOnly?.36:.48
   for(let step=0;step<this.steps;step++)for(let end=0;end<2;end++){
    const v=(index*this.steps+step)*2+end;mix.copy(c).lerp(d,(step+end)/this.steps).lerp(pale,hot?.1:.42)
    mix.toArray(a.color.array,v*3);a.aOpacity.array[v]=mode==='retrieval'&&trace?.available&&active.size&&!hot?.075:alpha
   }
  });a.color.needsUpdate=true;a.aOpacity.needsUpdate=true
 }
 update(positions,time,opacity,trace,reduced,moving){
  if(!this.line)return
  this.line.material.uniforms.reveal.value=opacity;this.line.visible=opacity>.001
  if(moving){
   const a=this.line.geometry.attributes.position.array
   this.edges.forEach((edge,index)=>{
    const from=positions.get(edge.from)?.position,to=positions.get(edge.to)?.position
    let output=index*this.steps*6
    if(!from||!to){a.fill(0,output,output+this.steps*6);return}
    const dx=to.x-from.x,dy=to.y-from.y,dz=to.z-from.z,length=Math.hypot(dx,dy,dz),bend=Math.min(45,length*.11)
    const vertical=Math.abs(dy)<length*.85
    let nx=vertical?-dz:0,ny=vertical?0:dz,nz=vertical?dx:-dy
    const norm=Math.hypot(nx,ny,nz)||1;nx/=norm;ny/=norm;nz/=norm
    for(let step=0;step<this.steps;step++)for(let end=0;end<2;end++){
     const t=(step+end)/this.steps,arc=4*t*(1-t)*bend
     a[output++]=from.x+dx*t+nx*arc;a[output++]=from.y+dy*t+ny*arc;a[output++]=from.z+dz*t+nz*arc
    }
   });this.line.geometry.attributes.position.needsUpdate=true
  }
  const flow=retrievalFlow(trace);this.flow.visible=flow.active&&!reduced&&opacity>.1
  if(!this.flow.visible)return
  const attributes=this.flow.geometry.attributes,color=new THREE.Color(flow.color)
  this.flowEdges.forEach((edge,index)=>{
   const from=positions.get(edge.from),to=positions.get(edge.to),t=(time*.00028+index*.23)%1
   if(!from||!to)return
   // Direction is the real relation's from -> to; a visual pulse never creates a traversal event.
   attributes.position.array.set(curvePoint(from.position.toArray(),to.position.toArray(),t),index*3)
   color.toArray(attributes.color.array,index*3);attributes.aOpacity.array[index]=.95*opacity;attributes.aSize.array[index]=5;attributes.aHot.array[index]=1
  })
  for(const value of Object.values(attributes))value.needsUpdate=true
  this.flow.material.uniforms.time.value=time
 }
 dispose(){if(this.line)releaseObject(this.line);if(this.flow)releaseObject(this.flow);this.line=null;this.flow=null}
}
