// Original chat attachments live in IndexedDB, separately from the bounded text history.
// Keys include the account and conversation; temporary object URLs are never persisted.
const temporary = new Map()
let opening
const key = (owner, session, id) => [String(owner), session, id]
const keyText = values => JSON.stringify(values)

export function normalizeChatImages(images) {
  if (!Array.isArray(images)) return []
  return images.filter(image => image && typeof image.id === 'string' && /^[\w-]{1,160}$/.test(image.id)
    && ['image/jpeg', 'image/png'].includes(image.type) && Number.isSafeInteger(image.size)
    && image.size > 0 && image.size <= 6 * 1024 * 1024).map(image => ({
    id: image.id, name: String(image.name || '图片').slice(0, 255), type: image.type, size: image.size,
  }))
}

function database() {
  if (!opening) opening = new Promise((resolve, reject) => {
    const request = indexedDB.open('mes-chat-images', 1)
    request.onupgradeneeded = () => {
      const store = request.result.createObjectStore('images', { keyPath: 'key' })
      store.createIndex('owner', 'owner')
    }
    request.onsuccess = () => {
      const db = request.result
      db.onversionchange = () => { db.close(); opening = undefined }
      resolve(db)
    }
    request.onerror = () => reject(request.error)
  }).catch(error => { opening = undefined; throw error })
  return opening
}

export async function saveChatImages(owner, session, images) {
  if (owner == null || !session) return false
  const records = images.map(image => ({ key: key(owner, session, image.id), owner: String(owner), blob: image.file }))
  records.forEach(record => temporary.set(keyText(record.key), record.blob))
  try {
    const db = await database()
    await new Promise((resolve, reject) => {
      const tx = db.transaction('images', 'readwrite')
      tx.oncomplete = resolve
      tx.onerror = tx.onabort = () => reject(tx.error)
      records.forEach(record => tx.objectStore('images').put(record))
    })
    records.forEach(record => temporary.delete(keyText(record.key)))
    return true
  } catch { return false } // Keep a usable in-page copy when browser storage is unavailable.
}

export async function readChatImage(owner, session, id) {
  if (owner == null || !session) return null
  const address = key(owner, session, id)
  if (temporary.has(keyText(address))) return temporary.get(keyText(address))
  const db = await database()
  return new Promise((resolve, reject) => {
    const request = db.transaction('images').objectStore('images').get(address)
    request.onsuccess = () => resolve(request.result?.blob || null)
    request.onerror = () => reject(request.error)
  })
}

// Match the actual retained text history, including its session/message limits and deletion.
export async function pruneChatImages(owner, sessions) {
  if (owner == null) return
  const keep = new Set(sessions.flatMap(session => session.messages.flatMap(message =>
    normalizeChatImages(message.images).map(image => keyText(key(owner, session.id, image.id))))))
  for (const address of temporary.keys()) if (JSON.parse(address)[0] === String(owner) && !keep.has(address)) temporary.delete(address)
  const db = await database()
  await new Promise((resolve, reject) => {
    const tx = db.transaction('images', 'readwrite'), store = tx.objectStore('images')
    tx.oncomplete = resolve
    tx.onerror = tx.onabort = () => reject(tx.error)
    const request = store.index('owner').openKeyCursor(IDBKeyRange.only(String(owner)))
    request.onsuccess = () => {
      const cursor = request.result
      if (!cursor) return
      if (!keep.has(keyText(cursor.primaryKey))) store.delete(cursor.primaryKey)
      cursor.continue()
    }
  })
}
