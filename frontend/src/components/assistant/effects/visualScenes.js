import * as T from 'three'
import { RoundedBoxGeometry } from 'three/addons/geometries/RoundedBoxGeometry.js'

const vertex = `varying vec2 vUv; void main(){vUv=uv;gl_Position=projectionMatrix*modelViewMatrix*vec4(position,1.);}`
const aurora = `
varying vec2 vUv; uniform float time; uniform vec2 pointer;
float hash(vec2 p){return fract(sin(dot(p,vec2(127.1,311.7)))*43758.5453);}
void main(){
 vec2 p=vUv+pointer*.025; float t=time*.13;
 float wave=sin(p.x*4.8+t)*.12+cos(p.x*8.-t*.7)*.06;
 float a=exp(-pow((p.y-.62-wave)/.16,2.));
 float b=exp(-pow((p.y-.35+wave*.8)/.19,2.));
 vec3 col=mix(vec3(1.),vec3(.69,.80,1.),a*.18);
 col=mix(col,vec3(.85,.77,.98),b*.13);
 vec2 grid=abs(fract(p*vec2(60.,40.))-.5);
 float dots=(1.-smoothstep(.025,.07,length(grid)))*smoothstep(.1,.65,distance(p,vec2(.5)));
 col-=dots*.11;
 float clear=exp(-length((p-vec2(.5,.5))*vec2(3.,4.)));
 col=mix(col,vec3(1.),clear*.58);
 for(int i=0;i<8;i++){float fi=float(i);vec2 dotp=vec2(fract(fi*.618+sin(t*.3+fi)*.025),fract(fi*.37+t*.015));float d=length((p-dotp)*vec2(1.5,1.));col-=vec3(.13,.09,.015)*exp(-d*d*18000.)*.4;}
 col+=(hash(gl_FragCoord.xy)-.5)*.004;
 gl_FragColor=vec4(col,1.);
}`
const glowFragment = `
uniform sampler2D image; uniform vec2 texel; uniform float strength; varying vec2 vUv;
vec4 bright(vec2 uv){vec4 c=texture2D(image,uv);float l=max(max(c.r,c.g),c.b);return c*smoothstep(.5,.92,l);}
void main(){
 vec4 base=texture2D(image,vUv), bloom=vec4(0.);
 for(int i=0;i<12;i++){float a=float(i)*.523599;vec2 d=vec2(cos(a),sin(a))*texel;
 bloom+=bright(vUv+d*3.)*.045+bright(vUv+d*8.)*.025+bright(vUv+d*15.)*.013;}
 gl_FragColor=vec4(base.rgb+bloom.rgb*strength,clamp(base.a+bloom.a*strength*.45,0.,1.));
 #include <colorspace_fragment>
}`

function disposeScene(scene) {
  const resources = new Set()
  scene.traverse(o => { if (o.geometry) resources.add(o.geometry); for (const m of [o.material].flat().filter(Boolean)) resources.add(m) })
  resources.forEach(r => r.dispose())
}
export function makeScene(kind) {
  const scene = new T.Scene()
  if (kind === 'aurora') {
    const camera = new T.OrthographicCamera(-1,1,1,-1,0,1)
    const material = new T.ShaderMaterial({ vertexShader:vertex, fragmentShader:aurora,
      uniforms:{time:{value:0},pointer:{value:new T.Vector2()}} })
    scene.add(new T.Mesh(new T.PlaneGeometry(2,2),material))
    return { scene,camera, update(t,p){material.uniforms.time.value=t; material.uniforms.pointer.value.lerp(new T.Vector2(p.x,p.y),.07)}, dispose(){disposeScene(scene)} }
  }
  const camera = new T.PerspectiveCamera(32,1,.1,40)
  camera.position.set(0,1,kind==='core'?6.5:4.4); camera.lookAt(0,0,0)
  scene.add(new T.HemisphereLight(0xd9eaff,0x4b5296,3))
  const light = new T.DirectionalLight(0xffffff,5); light.position.set(3,5,4); scene.add(light)
  const rim = new T.PointLight(0x5486ff,20,12); rim.position.set(-2,1,2);scene.add(rim)
  const root = new T.Group(); scene.add(root)
  const blue = new T.MeshPhysicalMaterial({color:0x3c75dc,metalness:.45,roughness:.19,clearcoat:1})
  const pale = new T.MeshPhysicalMaterial({color:0xe4f1ff,metalness:.18,roughness:.15,clearcoat:1})
  const glass = new T.MeshPhysicalMaterial({color:0x8ab5ff,metalness:.18,roughness:.09,transparent:true,opacity:.26,side:T.DoubleSide,depthWrite:false,clearcoat:1})
  const luminous = new T.MeshBasicMaterial({color:0x679aff,transparent:true,opacity:.8})
  const add = (geometry, material, x=0,y=0,z=0) => {const mesh = new T.Mesh(geometry,material);mesh.position.set(x,y,z);root.add(mesh);return mesh}
  const box = (w,h,d,m,x=0,y=0,z=0) => add(new RoundedBoxGeometry(w,h,d,2,.055),m,x,y,z)
  const animated=[]
  if (kind==='core') {
    for(let i=0;i<3;i++) {
      const shell=box(1.28-i*.2,.33,1.28-i*.2,glass,0,(i-1)*.39)
      shell.rotation.y=Math.PI/4
      const edges=new T.LineSegments(new T.EdgesGeometry(shell.geometry),new T.LineBasicMaterial({color:0x86aaff,transparent:true,opacity:.65}));shell.add(edges)
    }
    const heart=add(new T.IcosahedronGeometry(.34,1),blue);animated.push(heart)
    for(let i=0;i<2;i++) {
      const ring=add(new T.TorusGeometry(1.15+i*.18,.012,6,96),luminous)
      ring.rotation.set(1.05+i*.7,.35+i*.6,0);animated.push(ring)
    }
    const positions=[]
    for(let i=0;i<32;i++){const a=i*2.39996,r=1.3+(i%5)*.07;positions.push(Math.cos(a)*r,Math.sin(a*1.7)*.75,Math.sin(a)*r)}
    const geometry=new T.BufferGeometry();geometry.setAttribute('position',new T.Float32BufferAttribute(positions,3))
    const particleMaterial=new T.ShaderMaterial({transparent:true,depthWrite:false,
      vertexShader:`void main(){vec4 p=modelViewMatrix*vec4(position,1.);gl_Position=projectionMatrix*p;gl_PointSize=3.;}`,
      fragmentShader:`void main(){float a=1.-smoothstep(.12,.5,length(gl_PointCoord-.5));gl_FragColor=vec4(.36,.60,1.,a*.55);}`})
    const particles=new T.Points(geometry,particleMaterial);root.add(particles);animated.push(particles)
    // Fine latitudinal cage gives the glass volume a precise industrial silhouette.
    for(let i=0;i<5;i++){const ring=add(new T.TorusGeometry(.72,.0025,3,64),luminous);ring.rotation.x=Math.PI/2;ring.position.y=(i-2)*.12}
  } else if(kind==='order') {
    box(1.15,1.5,.12,pale);box(.75,.08,.04,blue,0,.4,.09)
    for(let i=0;i<3;i++) box(.75-i*.12,.045,.04,blue,-i*.06,.08-i*.23,.09)
    box(.4,.35,.16,blue,.5,-.55,.15)
  } else if(kind==='inventory') {
    for(const [x,y,z] of [[-.42,-.35,.25],[.42,-.35,.25],[0,.4,-.05]]) {
      const cube=box(.75,.7,.75,pale,x,y,z);cube.add(new T.LineSegments(new T.EdgesGeometry(cube.geometry),new T.LineBasicMaterial({color:0x4478d3})))
      box(.14,.71,.76,blue,x,y,z)
    }
  } else if(kind==='production') {
    box(1.9,.22,.8,blue,0,-.4);for(let i=0;i<4;i++)box(.09,.18,.88,pale,-.72+i*.48,-.25)
    for(let i=0;i<3;i++){const cube=box(.38,.42,.4,pale,-.6+i*.6,.05);animated.push(cube)}
    box(.12,.9,.15,blue,.7,.1,-.4);box(.5,.12,.15,blue,.5,.55,-.4)
  } else {
    box(1.4,1,.16,blue);box(1.22,.82,.04,pale,0,0,.1)
    const scan=box(1.45,.035,.06,luminous,0,0,.16);animated.push(scan)
    for(let i=-1;i<=1;i+=2){box(.12,.35,.1,blue,i*.85,i*.5);box(.35,.12,.1,blue,i*.73,i*.65)}
  }
  root.rotation.set(.12,-.4,0)
  const target=new T.WebGLRenderTarget(320,160,{depthBuffer:true})
  target.samples=4
  const postScene=new T.Scene(), postCamera=new T.OrthographicCamera(-1,1,1,-1,0,1)
  const postMaterial=new T.ShaderMaterial({vertexShader:vertex,fragmentShader:glowFragment,transparent:true,
    uniforms:{image:{value:target.texture},texel:{value:new T.Vector2(1/320,1/160)},strength:{value:.4}}})
  postScene.add(new T.Mesh(new T.PlaneGeometry(2,2),postMaterial))
  let speed=.25, rotation=0, previous=0
  return {scene,camera,render(renderer,w,h){
    if(kind!=='core'){renderer.render(scene,camera);return}
    if(target.width!==w||target.height!==h){target.setSize(w,h);postMaterial.uniforms.texel.value.set(1/w,1/h)}
    renderer.setRenderTarget(target);renderer.setViewport(0,0,w,h);renderer.clear();renderer.render(scene,camera)
    renderer.setRenderTarget(null);renderer.setViewport(0,0,w,h);renderer.clear();renderer.render(postScene,postCamera)
  },update(t,p,state){
    const dt=Math.min(.08,Math.max(0,t-previous));previous=t
    const desired={idle:.24,typing:.5,thinking:.85,working:1.2,complete:.2,waiting:.2,error:.1}[state]||.24
    speed+=(desired-speed)*.06;rotation+=dt*speed
    root.rotation.y=-.4+Math.sin(rotation*.45)*.25+p.x*.22
    root.rotation.x=.12+p.y*.12;root.position.y=Math.sin(t*1.2)*.06
    luminous.color.set(state==='complete'?0x54b9ba:state==='error'?0xd7a166:0x679aff)
    luminous.opacity=.65+Math.sin(t*2)*.15
    postMaterial.uniforms.strength.value=.3+speed*.38
    if(kind==='core')animated.forEach((o,i)=>{o.rotation.y=rotation*(i%2?1:-.6);o.rotation.z=rotation*.25})
    if(kind==='quality'&&animated[0])animated[0].position.y=Math.sin(t*1.7)*.42
    if(kind==='production')animated.forEach((o,i)=>o.position.y=.05+Math.sin(t*1.5+i)*.035)
  },dispose(){disposeScene(scene);disposeScene(postScene);target.dispose();blue.dispose();pale.dispose();glass.dispose();luminous.dispose()} }
}
