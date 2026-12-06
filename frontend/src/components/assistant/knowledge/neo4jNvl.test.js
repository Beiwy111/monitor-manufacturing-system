import test from 'node:test'
import assert from 'node:assert/strict'
import { projectNeo4j, toNvl, syncNvl, includeNeo4jNeighbors } from './neo4jNvl.js'

const node=(id,kind='Entity')=>({id,labels:['GraphNode',kind],properties:{name:id,quote:'真实证据',document_id:'manual'}})
const edge=(id,source,target)=>({id,source,target,type:'SUPPORTED_BY',properties:{quote:'原文'}})
const graph={nodes:[node('doc','Document'),node('a'),node('b'),node('c')],edges:[edge('ab','a','b'),edge('ba','b','a'),edge('bc','b','c')]}

test('core view prioritizes useful domain entities over document spokes and repeated evidence',()=>{
  const entity=(id,name,entityKind)=>({...node(id),properties:{name,entityKind}})
  const g={nodes:[node('P01','Document'),node('chunk','Chunk'),entity('y','YOLO-DEI','Method'),entity('m','Mura','DefectConcept'),entity('junk','KEYWORDS','Mention')],
    edges:[edge('doc-chunk','P01','chunk'),edge('ym','y','m'),edge('ym-again','y','m'),edge('my','m','y')]}
  const result=projectNeo4j(g)
  assert.deepEqual(result.nodes.map(n=>n.id),['y','m'])
  assert.equal(result.edges.length,2,'repeated evidence does not create a fan of parallel lines; reverse direction remains real')
  assert.deepEqual(projectNeo4j(g,{all:true}),g)
  const expanded=projectNeo4j(g,{expanded:['P01']})
  assert.ok(expanded.nodes.some(n=>n.id==='chunk'))
})

test('core public graph retains actual claim bridges instead of manufacturing entity relationships',()=>{
  const g={nodes:[{...node('a'),properties:{name:'缺陷检测',entityKind:'Method'}},{...node('b'),properties:{name:'Mura',entityKind:'DefectConcept'}},node('claim','Claim'),node('doc','Document')],
    edges:[edge('subject','a','claim'),edge('object','claim','b')]}
  const result=projectNeo4j(g)
  assert.deepEqual(result.nodes.map(n=>n.id),['a','b','claim'])
  assert.deepEqual(result.edges,g.edges)
})

test('core view uses real evidence chunks to connect useful entities without inventing an edge',()=>{
  const g={nodes:[{...node('a'),properties:{name:'YOLO-DEI',entityKind:'Method'}},{...node('b'),properties:{name:'Mura',entityKind:'DefectConcept'}},node('c','Chunk'),node('doc','Document')],
    edges:[edge('a-c','a','c'),edge('b-c','b','c'),edge('c-doc','c','doc')]}
  const view=projectNeo4j(g)
  assert.deepEqual(view.nodes.map(n=>n.id),['a','b','c'])
  assert.deepEqual(view.edges,g.edges.slice(0,2))
  assert.equal(view.nodes[0],g.nodes[0])
})

test('search expansion includes nonmatching neighbors only from the authorized full snapshot',()=>{
  const result=includeNeo4jNeighbors(graph,{nodes:[graph.nodes[2]],edges:[]},['b'])
  assert.deepEqual(result.nodes.map(n=>n.id),['a','b','c'])
  assert.equal(result.edges.length,3)
  assert.equal(result.nodes.some(n=>n.id==='doc'),false)
})

test('overview distributes its neighbor budget across documents instead of isolating the later documents',()=>{
  const g={nodes:[],edges:[]}
  for(let d=0;d<3;d++){
    g.nodes.push(node('d'+d,'Document'))
    for(let i=0;i<4;i++){g.nodes.push(node(`${d}-${i}`));g.edges.push(edge(`${d}-e${i}`,'d'+d,`${d}-${i}`))}
  }
  const view=projectNeo4j(g,{limit:6})
  for(let d=0;d<3;d++)assert.ok(view.edges.some(e=>e.source==='d'+d))
})

test('NVL mapping preserves real IDs, parallel directions and raw records without injecting coordinates',()=>{
  const mapped=toNvl(graph)
  assert.deepEqual(mapped.nodes.map(n=>n.id),graph.nodes.map(n=>n.id))
  assert.deepEqual(mapped.relationships.map(e=>[e.id,e.from,e.to,e.caption]),graph.edges.map(e=>[e.id,e.source,e.target,e.type]))
  assert.equal(mapped.nodes[1].raw,graph.nodes[1])
  assert.equal(mapped.relationships[0].raw,graph.edges[0])
  assert.equal(mapped.nodes[1].x,undefined)
  assert.notEqual(mapped.nodes[0].color,mapped.nodes[1].color)
})

test('overview is bounded; expansion and collapse use only real neighbors; all mode retains all edges',()=>{
  const overview=projectNeo4j(graph,{limit:2})
  assert.equal(overview.nodes.length,2)
  const expanded=projectNeo4j(graph,{limit:2,expanded:['b']})
  assert.ok(expanded.nodes.some(n=>n.id==='c'))
  assert.ok(expanded.edges.some(e=>e.id==='bc'))
  assert.deepEqual(projectNeo4j(graph,{limit:2,expanded:[]}),overview)
  assert.deepEqual(projectNeo4j(graph,{all:true}),graph)
  for(const e of expanded.edges)assert.ok(graph.edges.includes(e))
})

test('newly published records and focused nodes are visible even beyond overview budget',()=>{
  const view=projectNeo4j(graph,{limit:1,added:['c'],focus:{kind:'edge',id:'ab'}})
  assert.ok(view.nodes.some(n=>n.id==='c'))
  assert.ok(view.edges.some(e=>e.id==='ab'))
})

test('incremental sync updates changed captions, removes stale records and leaves camera/selection alone',()=>{
  const liveNodes=new Map(),liveRels=new Map()
  const nvl={
    removeRelationshipsWithIds(ids){ids.forEach(id=>liveRels.delete(id))},
    removeNodesWithIds(ids){ids.forEach(id=>liveNodes.delete(id))},
    addAndUpdateElementsInGraph(nodes,rels){nodes.forEach(n=>liveNodes.set(n.id,{...liveNodes.get(n.id),...n}));rels.forEach(e=>liveRels.set(e.id,{...liveRels.get(e.id),...e}))},
    fit(){assert.fail('refresh must not fit')},destroy(){assert.fail('refresh must not rebuild')},
  }
  let previous=syncNvl(nvl,null,toNvl(graph))
  liveNodes.get('a').selected=true
  const next={nodes:[{...node('a'),properties:{name:'更新名称'}},node('b'),node('new')],edges:[edge('new-edge','b','new')]}
  previous=syncNvl(nvl,previous,toNvl(next))
  assert.equal(liveNodes.get('a').caption,'更新名称')
  assert.equal(liveNodes.get('a').selected,true)
  assert.equal(liveNodes.has('doc'),false)
  assert.equal(liveRels.has('ab'),false)
  assert.equal(liveRels.get('new-edge').to,'new')
  assert.deepEqual(previous.added,['new'])
})
