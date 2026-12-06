import test from 'node:test'
import assert from 'node:assert/strict'
import { Worker } from 'node:worker_threads'
import { computeGraphLayout3D } from './graphLayout3D.js'
const distance=(a,b)=>Math.hypot(a.x-b.x,a.y-b.y,a.z-b.z)

test('independent 3D communities fill a volume without shelf-aligned axes',()=>{
 const nodes=Array.from({length:30},(_,i)=>({id:`isolate${i}`,type:'entity'}))
 const result=computeGraphLayout3D(nodes,[])
 for(const axis of ['x','y','z']) assert.ok(new Set(result.positions.map(point=>Math.round(point[axis]))).size>20)
})

test('3D collision envelope honors renderer supplied node radii',()=>{
 const nodes=[{id:'a',type:'entity',radius:95},{id:'b',type:'entity',radius:80}]
 const result=computeGraphLayout3D(nodes,[{from:'a',to:'b'}])
 assert.ok(distance(...result.positions)>=183)
})

test('native three-axis forces produce deterministic non-planar geometry without mutating evidence',()=>{
  assert.equal(typeof computeGraphLayout3D,'function')
  const nodes=Array.from({length:32},(_,i)=>({id:`n${i}`,type:'entity',evidence:[{page:i+1}]}))
  const edges=nodes.slice(1).map((node,i)=>({from:`n${i}`,to:node.id,weight:2}))
  const input=structuredClone({nodes,edges})
  const result=computeGraphLayout3D(nodes,edges)
  assert.deepEqual(result,computeGraphLayout3D([...nodes].reverse(),[...edges].reverse()))
  assert.deepEqual({nodes,edges},input)
  assert.equal(result.positions.length,32)
  const means=['x','y','z'].map(axis=>result.positions.reduce((sum,p)=>sum+p[axis],0)/32)
  const c=Array.from({length:3},(_,a)=>Array.from({length:3},(_,b)=>result.positions.reduce((sum,p)=>sum+(p[['x','y','z'][a]]-means[a])*(p[['x','y','z'][b]]-means[b]),0)/32))
  const determinant=c[0][0]*(c[1][1]*c[2][2]-c[1][2]*c[2][1])-c[0][1]*(c[1][0]*c[2][2]-c[1][2]*c[2][0])+c[0][2]*(c[1][0]*c[2][1]-c[1][1]*c[2][0])
  assert.ok(determinant/(c[0][0]+c[1][1]+c[2][2])**3>0.001,'nodes must occupy a volume, not a tilted plane')
  assert.deepEqual(JSON.parse(JSON.stringify(result)),result)
})

test('retained 3D anchors stay fixed through expansion; 2D/nonfinite cache entries are ignored',()=>{
  assert.equal(typeof computeGraphLayout3D,'function')
  const nodes=Array.from({length:12},(_,i)=>({id:`n${i}`,type:'entity'})),edges=nodes.slice(1).map(n=>({from:'n0',to:n.id}))
  const previous=computeGraphLayout3D(nodes,edges)
  const expanded=computeGraphLayout3D([...nodes,{id:'new',type:'chunk'}],[...edges,{from:'n0',to:'new',label:'提及'}],{previous})
  for(const point of previous.positions)assert.deepEqual(expanded.positions.find(p=>p.id===point.id),point)
  for(const point of expanded.positions)assert.ok(['x','y','z'].every(axis=>Number.isFinite(point[axis])))
  const ignored=computeGraphLayout3D(nodes,edges,{previous:[{id:'n0',x:Infinity,y:2,z:3},{id:'n1',x:1,y:2}]})
  assert.deepEqual(ignored,previous)
})

test('spring strengths respond to actual relation weights',()=>{
  assert.equal(typeof computeGraphLayout3D,'function')
  const nodes=[{id:'a',type:'entity'},{id:'b',type:'entity'}]
  const weak=computeGraphLayout3D(nodes,[{from:'a',to:'b',weight:0.05}])
  const strong=computeGraphLayout3D(nodes,[{from:'a',to:'b',weight:8}])
  assert.ok(distance(...strong.positions)<distance(...weak.positions)*0.8)
})

test('incremental layout repairs colliding legacy anchors while retaining unaffected coordinates',()=>{
 const nodes=[{id:'a',type:'entity'},{id:'b',type:'document'},{id:'c',type:'entity'}]
 const previous=[{id:'a',x:0,y:0,z:0},{id:'b',x:0,y:0,z:0},{id:'c',x:500,y:0,z:0}]
 const result=computeGraphLayout3D(nodes,[],{previous})
 assert.ok(distance(result.positions.find(p=>p.id==='a'),result.positions.find(p=>p.id==='b'))>60)
 assert.deepEqual(result.positions.find(p=>p.id==='c'),previous[2])
})

test('component packing preserves disconnected records and bounds without synthetic facts',()=>{
  assert.equal(typeof computeGraphLayout3D,'function')
  const nodes=Array.from({length:28},(_,i)=>({id:String(i),type:'entity'}))
  const edges=[{from:'0',to:'1'},{from:'1',to:'1'},{from:'2',to:'missing'}]
  const result=computeGraphLayout3D(nodes,edges)
  assert.equal(result.positions.length,28)
  assert.deepEqual(Object.keys(result).sort(),['bounds','positions'])
  for(const point of result.positions)for(const [axis,i]of [['x',0],['y',1],['z',2]]){
    assert.ok(point[axis]>=result.bounds.min[i]&&point[axis]<=result.bounds.max[i])
  }
  for(let i=0;i<result.positions.length;i++)for(let j=i+1;j<result.positions.length;j++)assert.ok(distance(result.positions[i],result.positions[j])>45)
  assert.deepEqual(computeGraphLayout3D([],[]),{positions:[],bounds:{min:[0,0,0],max:[0,0,0]}})
})

test('only explicitly marked aggregate display edges become springs; all input provenance is preserved',()=>{
  const nodes=[{id:'a',type:'document'},{id:'b',type:'community',communityId:'community:a',memberIds:['original:1','original:2']}]
  const edge={from:'a',to:'b',synthetic:true,count:3,originalEdges:[{from:'a',to:'original:1',label:'包含',evidence:[{page:2}]}]}
  const snapshot=structuredClone({nodes,edge})
  const disconnected=computeGraphLayout3D(nodes,[])
  assert.deepEqual(computeGraphLayout3D(nodes,[edge]),disconnected)
  const display=computeGraphLayout3D(nodes,[{...edge,aggregationOnly:true}])
  assert.notDeepEqual(display.positions,disconnected.positions)
  assert.deepEqual({nodes,edge},snapshot)
  assert.deepEqual(Object.keys(display).sort(),['bounds','positions'])
})

test('given topology communities form distinct three-dimensional neighborhoods',()=>{
  const nodes=Array.from({length:16},(_,i)=>({id:String(i),type:'entity'})),edges=[]
  for(let start=0;start<16;start+=8)for(let a=start;a<start+8;a++)for(let b=a+1;b<start+8;b++)edges.push({from:String(a),to:String(b),weight:2})
  edges.push({from:'7',to:'8',weight:0.05})
  const communities=[{id:'one',members:nodes.slice(0,8).map(n=>n.id)},{id:'two',members:nodes.slice(8).map(n=>n.id)}]
  const result=computeGraphLayout3D(nodes,edges,{communities}),positions=new Map(result.positions.map(p=>[p.id,p]))
  const centers=communities.map(group=>Object.fromEntries(['x','y','z'].map(axis=>[axis,group.members.reduce((sum,id)=>sum+positions.get(id)[axis],0)/8])))
  const meanRadius=communities.reduce((sum,group,i)=>sum+group.members.reduce((subtotal,id)=>subtotal+distance(positions.get(id),centers[i]),0),0)/16
  assert.ok(distance(...centers)>meanRadius*2,'community centers must separate their actual local neighborhoods')
})

function nextMessage(worker,predicate){return new Promise((resolve,reject)=>{
  const message=value=>{if(predicate(value)){worker.off('message',message);worker.off('error',error);resolve(value)}}
  const error=value=>{worker.off('message',message);reject(value)}
  worker.on('message',message);worker.once('error',error)
})}

test('actual worker serializes request ids, rejects malformed inputs, and terminates an in-flight layout',async()=>{
  const moduleUrl=new URL('./graphLayout3D.worker.js',import.meta.url).href
  // Adapt the browser worker's self boundary to Node's real worker thread.
  const source=`import {parentPort} from 'node:worker_threads';globalThis.self={postMessage:value=>parentPort.postMessage(value)};await import(${JSON.stringify(moduleUrl)});parentPort.on('message',data=>{parentPort.postMessage({started:data.requestId});self.onmessage({data})});parentPort.postMessage({ready:true});`
  const worker=new Worker(new URL(`data:text/javascript,${encodeURIComponent(source)}`),{type:'module'})
  try{
    await nextMessage(worker,value=>value.ready)
    const first=nextMessage(worker,value=>value.requestId===11)
    worker.postMessage({requestId:11,nodes:[{id:'one',type:'entity'}],edges:[]})
    const success=await first
    assert.equal(success.result.positions.length,1)
    assert.deepEqual(success,JSON.parse(JSON.stringify(success)))
    const invalid=nextMessage(worker,value=>value.requestId===12)
    worker.postMessage({requestId:12,nodes:null,edges:[]})
    assert.equal(typeof (await invalid).error,'string')
    const nodes=Array.from({length:3000},(_,i)=>({id:String(i),type:'entity'}))
    const started=nextMessage(worker,value=>value.started===13),results=[]
    worker.on('message',value=>{if(value.requestId===13)results.push(value)})
    worker.postMessage({requestId:13,nodes,edges:nodes.slice(1).map(n=>({from:'0',to:n.id}))})
    await started
    await worker.terminate()
    assert.deepEqual(results,[],'cancelled work must never publish stale geometry')
  }finally{await worker.terminate()}
})

test('1000 and 3000 nodes retain finite collision clearance within a bounded worker budget',()=>{
  assert.equal(typeof computeGraphLayout3D,'function')
  for(const count of [1000,3000]){
    const nodes=Array.from({length:count},(_,i)=>({id:String(i),type:i%30===0?'document':'chunk'}))
    const edges=nodes.slice(1).flatMap((node,i)=>[{from:String(i),to:node.id},{from:String(Math.floor(i/30)*30),to:node.id,label:'包含'}])
    const membership=Object.fromEntries(nodes.map((n,i)=>[n.id,`g${Math.floor(i/60)}`]))
    const started=performance.now(),result=computeGraphLayout3D(nodes,edges,{membership})
    const elapsed=performance.now()-started
    assert.equal(result.positions.length,count)
    assert.ok(elapsed<15000,`${count} nodes took ${elapsed.toFixed(0)}ms`)
    const cells=new Map(),cellSize=46
    for(const p of result.positions){
      assert.ok(['x','y','z'].every(axis=>Number.isFinite(p[axis])))
      const xyz=[p.x,p.y,p.z].map(v=>Math.floor(v/cellSize))
      for(let dx=-1;dx<=1;dx++)for(let dy=-1;dy<=1;dy++)for(let dz=-1;dz<=1;dz++){
        for(const q of cells.get(`${xyz[0]+dx},${xyz[1]+dy},${xyz[2]+dz}`)||[])assert.ok(distance(p,q)>45)
      }
      const key=xyz.join(',');if(!cells.has(key))cells.set(key,[]);cells.get(key).push(p)
    }
    console.log(`3D layout ${count} nodes: ${elapsed.toFixed(0)}ms`)
  }
})
