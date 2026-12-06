import { mkdirSync } from 'node:fs'
import { dirname } from 'node:path'
import { fileURLToPath } from 'node:url'

export function artifactPath(name) {
  const path = fileURLToPath(new URL(`../node_modules/.cache/mes/${name}`, import.meta.url))
  mkdirSync(dirname(path), { recursive: true })
  return path
}
