import { computeDisplayLayout, computeGraphLayout } from './graphLayout.js'
import { detectCommunities } from './graphCommunities.js'

self.onmessage = ({ data }) => {
  const { requestId, nodes, edges, options, kind } = data
  try {
    // The viewport only lays out its bounded selection. Full topology is needed
    // for real community/bridge metadata, not for positioning thousands of
    // hidden fragments that never reach the renderer.
    const result = kind === 'metadata' ? { ...detectCommunities(nodes, edges), positions: [] } :
      (kind==='projection' ? computeDisplayLayout : computeGraphLayout)(nodes, edges, options)
    self.postMessage({ requestId, result })
  } catch (error) {
    self.postMessage({ requestId, error: error instanceof Error ? error.message : String(error) })
  }
}
