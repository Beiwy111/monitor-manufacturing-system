import * as THREE from 'three'

// Standard physically lit instances write depth. Alpha hashing is only used
// while nodes enter/leave; ordinary nodes are opaque, not blended bubbles.
export function solidNodeMaterial(){
 const material=new THREE.MeshStandardMaterial({roughness:.43,metalness:.12,transparent:false,depthWrite:true,alphaHash:true})
 material.onBeforeCompile=shader=>{
  shader.vertexShader=shader.vertexShader.replace('#include <common>','#include <common>\nattribute float aOpacity; varying float vNodeOpacity;')
   .replace('#include <begin_vertex>','#include <begin_vertex>\nvNodeOpacity=aOpacity;')
  shader.fragmentShader=shader.fragmentShader.replace('#include <common>','#include <common>\nvarying float vNodeOpacity;')
   .replace('#include <color_fragment>','#include <color_fragment>\ndiffuseColor.a *= clamp(vNodeOpacity,0.,1.);')
 }
 material.customProgramCacheKey=()=> 'knowledge-solid-instance-v1'
 return material
}

const instanceVertex=`
attribute float aOpacity;
varying vec3 vTint; varying vec3 vNormal; varying vec3 vEye; varying vec2 vUv; varying float vOpacity;
void main(){
 vec4 local=instanceMatrix*vec4(position,1.0);vec4 view=modelViewMatrix*local;
 #ifdef USE_INSTANCING_COLOR
 vTint=instanceColor;
 #else
 vTint=vec3(.45,.62,.82);
 #endif
 vNormal=normalize(normalMatrix*mat3(instanceMatrix)*normal);vEye=-view.xyz;vUv=uv;vOpacity=aOpacity;
 gl_Position=projectionMatrix*view;
}`
export function crystalMaterial(){return new THREE.ShaderMaterial({transparent:true,depthWrite:false,side:THREE.FrontSide,
  vertexShader:instanceVertex,fragmentShader:`
varying vec3 vTint;varying vec3 vNormal;varying vec3 vEye;varying float vOpacity;
void main(){
 vec3 n=normalize(vNormal),eye=normalize(vEye);float facing=abs(dot(n,eye));
 float fresnel=pow(1.0-facing,2.2);float light=max(0.0,dot(n,normalize(vec3(-.5,.8,1.0))));
 float specular=pow(max(0.0,dot(reflect(-normalize(vec3(-.5,.8,1.0)),n),eye)),38.0);
 vec3 tint=mix(vTint,vec3(.96,.985,1.),.30+light*.35);
 tint=mix(tint,vTint*.68,fresnel*.64)+specular*.35;
 gl_FragColor=vec4(tint,(.46+.44*fresnel+.10*light)*vOpacity);
 #include <colorspace_fragment>
}`})}

export function documentMaterial(){return new THREE.ShaderMaterial({transparent:true,depthWrite:false,side:THREE.DoubleSide,
 vertexShader:instanceVertex,fragmentShader:`
varying vec3 vTint;varying vec3 vNormal;varying vec3 vEye;varying vec2 vUv;varying float vOpacity;
float band(float a,float b,float v){return smoothstep(a-.012,a,v)*(1.-smoothstep(b,b+.012,v));}
void main(){
 vec2 uv=vUv;float edge=min(min(uv.x,1.-uv.x),min(uv.y,1.-uv.y));
 float border=1.-smoothstep(.018,.036,edge);
 float lines=band(.23,.74,uv.x)*(band(.29,.32,uv.y)+band(.43,.46,uv.y)+band(.57,.60,uv.y));
 float title=band(.23,.53,uv.x)*band(.72,.77,uv.y);
 float fold=step(.70,uv.x)*step(.80,uv.y)*step(1.67,uv.x+uv.y);
 vec3 paper=mix(vec3(.96,.98,1.),vTint,.13);
 paper=mix(paper,vTint*.62,min(1.,border*.55+lines*.78+title+fold*.48));
 float facing=abs(dot(normalize(vNormal),normalize(vEye)));
 gl_FragColor=vec4(paper,(.68+.22*facing)*vOpacity);
 #include <colorspace_fragment>
}`})}

export function pointMaterial({halo=false}={}) {return new THREE.ShaderMaterial({transparent:true,depthWrite:false,
 uniforms:{time:{value:0},pixelRatio:{value:1},motion:{value:1},opacity:{value:1}},
 vertexShader:`attribute float aSize;attribute float aOpacity;attribute float aHot;varying vec3 vTint;varying float vOpacity;
 uniform float time;uniform float pixelRatio;uniform float motion;uniform float opacity;
 void main(){vTint=color;vOpacity=aOpacity*opacity;vec4 p=modelViewMatrix*vec4(position,1.);
 float pulse=1.+sin(time*.0009)*.055*aHot*motion;
 gl_PointSize=clamp(aSize*900./max(30.,-p.z)*pixelRatio*pulse,${halo?'1.5':'2.6'}*pixelRatio,${halo?'240.':'48.'}*pixelRatio);gl_Position=projectionMatrix*p;}`,
 vertexColors:true,fragmentShader:halo?`
 varying vec3 vTint;varying float vOpacity;void main(){float r=length(gl_PointCoord-.5)*2.;if(r>1.)discard;
 float glow=exp(-r*r*4.5)*smoothstep(1.,.55,r);gl_FragColor=vec4(vTint,glow*.25*vOpacity);
 #include <colorspace_fragment>
 }`:`
 varying vec3 vTint;varying float vOpacity;void main(){float r=length(gl_PointCoord-.5)*2.;if(r>1.)discard;
 float core=exp(-r*r*18.);float glow=exp(-r*r*4.0)*smoothstep(1.,.65,r);
 vec3 col=mix(vTint,vec3(.98,1.,1.),core*.68);gl_FragColor=vec4(col,(core*.8+glow*.5)*vOpacity);
 #include <colorspace_fragment>
 }`})}

export function pointGeometry(nodes){
 const geo=new THREE.BufferGeometry(),length=nodes.length
 for(const [name,size]of [['position',3],['color',3],['aSize',1],['aOpacity',1],['aHot',1]])geo.setAttribute(name,new THREE.BufferAttribute(new Float32Array(length*size),size))
 return geo
}
export function releaseObject(object){
 object.parent?.remove(object);object.geometry?.dispose()
 for(const material of Array.isArray(object.material)?object.material:[object.material])if(material){for(const value of Object.values(material))if(value?.isTexture)value.dispose();material.dispose()}
 object.dispose?.()
}
