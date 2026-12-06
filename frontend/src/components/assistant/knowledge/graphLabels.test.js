import test from 'node:test'
import assert from 'node:assert/strict'
import { placeGraphLabels, graphLabelPriority, graphLabelEligible, graphLabelText } from './graphLabels.js'

const overlap=(a,b)=>a.x<b.x+b.width&&a.x+a.width>b.x&&a.y<b.y+b.height&&a.y+a.height>b.y
test('screen-space labels never overlap even when every candidate is important',()=>{
 const candidates=Array.from({length:120},(_,i)=>({id:String(i),x:100+i%12*42,y:70+Math.floor(i/12)*35,radius:9,text:'知识关联 '+i,priority:1000-i}))
 const labels=placeGraphLabels(candidates,{width:720,height:480,measure:text=>text.length*12,maxLabels:40})
 assert.ok(labels.length>=8&&labels.length<=40)
 for(let i=0;i<labels.length;i++){
  const a=labels[i];assert.ok(a.x>=0&&a.y>=0&&a.x+a.width<=720&&a.y+a.height<=480)
  for(const b of labels.slice(i+1))assert.ok(!overlap(a,b))
  for(const node of candidates)assert.ok(!overlap(a,{x:node.x-node.radius,y:node.y-node.radius,width:node.radius*2,height:node.radius*2}))
 }
 assert.deepEqual(labels,placeGraphLabels([...candidates].reverse(),{width:720,height:480,measure:text=>text.length*12,maxLabels:40}))
})
test('selected and search labels win collisions; true bridge labels outrank high-degree ordinary nodes',()=>{
 const p=(id,metadata={},state={})=>graphLabelPriority({id,type:'entity'},metadata,state)
 assert.ok(p('a',{}, {selected:'a'})>p('b',{search:true}))
 assert.ok(p('a',{}, {selected:'a'})>p('b',{search:true,retrieval:true,bridge:true,representative:true,score:1},{active:new Set(['b'])}))
 assert.ok(p('a',{search:true})>p('b',{bridge:true,bridgeScore:1,score:1}))
 assert.ok(p('a',{bridge:true,bridgeScore:1})>p('b',{score:1,weightedDegree:1000}))
 const candidates=['ordinary','selected'].map(id=>({id,x:100,y:70,radius:8,text:id,priority:id==='selected'?1000:1}))
 assert.equal(placeGraphLabels(candidates,{width:200,height:100,measure:()=>140,maxLabels:1})[0].id,'selected')
})

test('generic relation labels yield to readable entity and aggregate labels',()=>{
 const relation={id:'r',type:'relation',label:'共现'},entity={id:'e',type:'entity',label:'液晶屏'},group={id:'g',type:'community',label:'液晶屏显示品质分析以及维修方式的资料 +125',count:125}
 assert.equal(graphLabelEligible(relation,{bridge:true,representative:true,score:1}),false)
 assert.equal(graphLabelEligible(relation,{bridge:true},{active:new Set(['r'])}),false)
 for(const metadata of [{search:true},{retrieval:true}])assert.equal(graphLabelEligible(relation,metadata),true)
 assert.equal(graphLabelEligible(relation,{}, {selected:'r'}),true)
 assert.equal(graphLabelEligible(entity),true)
 assert.ok(graphLabelPriority(group)>graphLabelPriority(relation,{bridge:true,score:1}))
 assert.ok(graphLabelText(group).endsWith('+125'))
 assert.ok(Array.from(graphLabelText(group)).length<=20)
})
