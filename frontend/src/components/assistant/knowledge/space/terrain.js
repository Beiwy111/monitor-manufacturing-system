import * as THREE from 'three'
import { projectionFrame, terrainGrid } from './mapping.js'
// One continuous density scale shared with the legend. Community color belongs to
// the samples, not the surface: equal heights always have equal colors.
export const DENSITY_STOPS=Object.freeze([{at:0,color:'#edf6fb'},{at:.25,color:'#8cd2db'},{at:.5,color:'#279f9c'},{at:.75,color:'#4668c0'},{at:1,color:'#593f9c'}])
export function densityColor(value,target=new THREE.Color()){
 const t=Math.max(0,Math.min(1,value)),index=Math.min(DENSITY_STOPS.length-2,Math.floor(t*4)),from=DENSITY_STOPS[index],to=DENSITY_STOPS[index+1]
 return target.set(from.color).lerp(new THREE.Color(to.color),(t-from.at)/(to.at-from.at))
}

export function createKnowledgeTerrain(space){
 const grid=terrainGrid(space),frame=projectionFrame(space)
 if(!grid||!frame)return null
 const positions=new Float32Array(grid.width*grid.height*3),colors=new Float32Array(positions.length),densities=new Float32Array(grid.width*grid.height),indices=[]
 const [xmin,xmax,ymin,ymax]=grid.bounds,color=new THREE.Color()
 for(let row=0;row<grid.height;row++)for(let col=0;col<grid.width;col++){
  const i=row*grid.width+col,x=xmin+(xmax-xmin)*col/(grid.width-1),y=ymin+(ymax-ymin)*row/(grid.height-1),height=grid.heights[i]/grid.max
  positions.set([(x-frame.center[0])*frame.scale,height*160-70,-(y-frame.center[1])*frame.scale],i*3);densities[i]=height
  densityColor(height,color).toArray(colors,i*3)
  if(col<grid.width-1&&row<grid.height-1){const a=i,b=i+1,c=i+grid.width,d=c+1;indices.push(a,b,c,b,d,c)}
 }
 const geometry=new THREE.BufferGeometry();geometry.setAttribute('position',new THREE.BufferAttribute(positions,3));geometry.setAttribute('color',new THREE.BufferAttribute(colors,3));geometry.setAttribute('density',new THREE.BufferAttribute(densities,1));geometry.setIndex(indices);geometry.computeVertexNormals()
 const material=new THREE.ShaderMaterial({transparent:true,side:THREE.DoubleSide,depthWrite:true,vertexColors:true,
  uniforms:{reveal:{value:0}},vertexShader:`attribute float density;varying float vDensity;varying vec3 vTint;varying vec3 vNormal;uniform float reveal;
  void main(){vDensity=density;vTint=color;vNormal=normalize(normalMatrix*normal);vec3 p=position;p.y=mix(-82.,p.y,reveal);gl_Position=projectionMatrix*modelViewMatrix*vec4(p,1.);}`,
  fragmentShader:`varying float vDensity;varying vec3 vTint;varying vec3 vNormal;uniform float reveal;
  void main(){float levels=vDensity*10.;float line=abs(fract(levels-.5)-.5)/max(fwidth(levels),.025);float contour=(1.-smoothstep(.45,1.2,line))*step(.05,vDensity)*step(vDensity,.95);
  float light=.88+.12*max(dot(normalize(vNormal),normalize(vec3(-.4,.8,.6))),0.);vec3 tint=vTint*light;
  tint=mix(tint,vec3(.06,.18,.31),contour*.30);float alpha=reveal;
  gl_FragColor=vec4(tint,alpha);\n#include <colorspace_fragment>\n}`})
 const mesh=new THREE.Mesh(geometry,material);mesh.renderOrder=0;mesh.userData.terrain=true;return mesh
}
