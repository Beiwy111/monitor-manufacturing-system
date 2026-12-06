import test from 'node:test'
import assert from 'node:assert/strict'
import {readFile} from 'node:fs/promises'
import {createRequire} from 'node:module'
import {pathToFileURL} from 'node:url'
import {parse,compileScript} from '@vue/compiler-sfc'
import {createSSRApp} from 'vue'
import {renderToString} from '@vue/server-renderer'

test('terrain legend renders real topic counts and explicit density/projection meaning',async()=>{
 const source=await readFile(new URL('./KnowledgeTerrainLegend.vue',import.meta.url),'utf8')
 const {descriptor}=parse(source)
 const require=createRequire(import.meta.url)
 const compiled=compileScript(descriptor,{id:'terrain-legend-test',inlineTemplate:true}).content.replace(/from (['"])([^'"]+)\1/g,(_,quote,name)=>{
  const url=name.startsWith('.')?new URL(name,import.meta.url).href:pathToFileURL(require.resolve(name)).href
  return `from '${url}'`
 })
 const component=(await import('data:text/javascript;base64,'+Buffer.from(compiled).toString('base64'))).default
 const html=await renderToString(createSSRApp(component,{space:{method:'PCA',revision:'actual',points:[{id:'actual-id'}],
  clusters:[{id:'cluster-1',label:'Mura defects · surface inspection',count:1}],landscape:{size:64},explainedVariance:[.15,.07,.06]}}))
 assert.match(html,/Mura defects/);assert.match(html,/1 个真实片段/);assert.match(html,/64×64/)
 assert.match(html,/22% 方差/);assert.match(html,/不代表知识质量或检索得分/)
})
