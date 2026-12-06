import test from 'node:test'
import assert from 'node:assert/strict'
import { solidNodeMaterial } from './materials.js'
import { CurvedKnowledgeEdges } from './curvedEdges.js'
import { Scene } from 'three'

test('ordinary 3D nodes use lit depth-writing material without transparent blending',()=>{
 const material=solidNodeMaterial()
 assert.equal(material.isMeshStandardMaterial,true)
 assert.equal(material.transparent,false)
 assert.equal(material.depthWrite,true)
 assert.ok(material.roughness>=.3&&material.roughness<=.7)
 assert.equal(material.alphaHash,true)
 material.dispose()
})

test('retrieval view without actual receipt keeps normal graph edges readable',()=>{
 const scene=new Scene(),edges=new CurvedKnowledgeEdges(scene)
 edges.build({nodes:[],edges:[{from:'a',to:'b',label:'使用'}]},{},{})
 edges.style(new Set(),{available:false},'retrieval')
 assert.ok(edges.line.geometry.attributes.aOpacity.array[0]>=.35)
 edges.dispose()
})
