import test from 'node:test'
import assert from 'node:assert/strict'
import { canOpenNeo4j, neo4jSources, neo4jQueries, nativeBrowserUrl } from './neo4jGuide.js'

test('native iframe uses fixed Browser origin, explicit database and bounded edit query without credentials',()=>{
  for(const scope of ['public','uploads']){
    const url=new URL(nativeBrowserUrl(scope,'chunks'))
    assert.equal(url.origin,scope==='uploads'?'http://localhost:17474':'http://127.0.0.1:17474')
    assert.equal(url.pathname,'/browser/')
    assert.equal(url.username+url.password,'')
    assert.equal(url.searchParams.get('db'),'neo4j')
    assert.equal(url.searchParams.get('cmd'),'edit')
    assert.match(url.searchParams.get('arg'),/RETURN.*LIMIT/s)
    assert.equal(url.searchParams.get('dbms'),scope==='uploads'?'bolt://127.0.0.1:17688':'bolt://127.0.0.1:17687')
  }
  assert.throws(()=>nativeBrowserUrl('https://evil.test','chunks'))
  assert.throws(()=>nativeBrowserUrl('public','DELETE'))
})

test('Neo4j entry requires explicit administrator and local workstation', () => {
  for (const hostname of ['localhost', '127.0.0.1', '[::1]']) assert.equal(canOpenNeo4j('ADMIN', hostname), true)
  for (const role of [undefined, '', 'QC', 'OPERATOR', 'admin', 'CUSTOMER']) assert.equal(canOpenNeo4j(role, 'localhost'), false)
  for (const host of ['mes.company.test', '192.168.1.5', 'localhost.evil.test']) assert.equal(canOpenNeo4j('ADMIN', host), false)
})

test('Browser destinations contain no credentials and share public Browser for private Bolt', () => {
  assert.equal(neo4jSources.length, 2)
  for (const source of neo4jSources) {
    const url = new URL(source.browser)
    assert.equal(url.hostname, source.id==='uploads'?'localhost':'127.0.0.1')
    assert.equal(url.port, '17474')
    assert.equal(url.username + url.password + url.search, '')
  }
  assert.equal(neo4jSources[1].bolt, 'bolt://127.0.0.1:17688')
})

test('queries are bounded reads, distinguish public evidence and private unreviewed relationships', () => {
  for (const scope of ['public', 'uploads']) {
    const examples = neo4jQueries(scope)
    assert.ok(examples.length >= 3)
    for (const example of examples) {
      assert.match(example.query, /\bRETURN\b/)
      assert.match(example.query, /\bLIMIT\b/)
      assert.doesNotMatch(example.query, /\b(CREATE|MERGE|DELETE|SET|DROP|REMOVE|LOAD|CALL)\b/)
    }
  }
  assert.ok(neo4jQueries('uploads').some(x => x.query.includes('EVIDENCED_RELATION')))
  assert.ok(neo4jQueries('public').some(x => x.query.includes('SUPPORTED_BY')))
  assert.deepEqual(neo4jQueries('unknown'), [])
})

test('native Browser connections have isolated local storage origins',()=>{assert.notEqual(new URL(nativeBrowserUrl('public')).origin,new URL(nativeBrowserUrl('uploads')).origin)})
