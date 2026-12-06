let primaryUntil = 0
export function markPrimaryReads() { primaryUntil = Date.now() + 4000 }
export function needsPrimaryRead() { return Date.now() < primaryUntil }

export function startProductionEvents({ token, onChange, origin = window.location.origin, WebSocketClass = WebSocket, schedule = setTimeout, cancel = clearTimeout }) {
  if (!token) return () => {}
  let socket, retry, stopped = false, attempts = 0
  const seen = new Set()
  function connect() {
    if (stopped) return
    socket = new WebSocketClass(origin.replace(/^http/, 'ws') + '/api/training/events')
    socket.onopen = () => socket.send(JSON.stringify({ type: 'authenticate', token }))
    socket.onmessage = ({ data }) => {
      if (stopped) return
      let event
      try { event = JSON.parse(data) } catch { return }
      if (event.type === 'ping') { socket.send(JSON.stringify({ type: 'pong' })); return }
      if (event.type === 'ready') { attempts = 0; markPrimaryReads(); onChange(event); return }
      if (event.type !== 'business.changed' || typeof event.eventId !== 'string' || seen.has(event.eventId)) return
      seen.add(event.eventId)
      if (seen.size > 1024) seen.delete(seen.values().next().value)
      markPrimaryReads()
      onChange(event)
    }
    socket.onclose = () => { if (!stopped) retry = schedule(connect, Math.min(15000, 1000 * 2 ** attempts++)) }
    socket.onerror = () => socket.close()
  }
  connect()
  return () => { stopped = true; cancel(retry); socket?.close() }
}
