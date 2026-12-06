import { test } from 'node:test'
import assert from 'node:assert/strict'
import { startProductionEvents } from '../src/utils/productionEvents.js'
test('authentication stays out of URLs, duplicate messages refresh once and logout cancels reconnect', () => {
  const sockets = [], jobs = new Map(); let next = 0; const changes = []
  class Socket { constructor(url) { this.url=url; this.sent=[]; sockets.push(this) } send(value) { this.sent.push(JSON.parse(value)) } close() { this.onclose?.() } }
  const stop = startProductionEvents({token:'private-token',origin:'http://127.0.0.1:28090',WebSocketClass:Socket,onChange:e=>changes.push(e),schedule:fn=>{jobs.set(++next,fn);return next},cancel:id=>jobs.delete(id)})
  assert.equal(sockets[0].url,'ws://127.0.0.1:28090/api/training/events');sockets[0].onopen();assert.deepEqual(sockets[0].sent,[{type:'authenticate',token:'private-token'}])
  sockets[0].onmessage({data:JSON.stringify({type:'business.changed',eventId:'event-1'})});sockets[0].onmessage({data:JSON.stringify({type:'business.changed',eventId:'event-1'})});assert.equal(changes.length,1)
  sockets[0].onclose();assert.equal(jobs.size,1);stop();assert.equal(jobs.size,0)
})
