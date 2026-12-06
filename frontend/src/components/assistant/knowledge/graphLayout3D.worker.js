import { computeGraphLayout3D } from './graphLayout3D.js'

// The controller cancels obsolete calculations by terminating this worker.
// The force simulation is bounded and stopped; it never creates a render loop.
self.onmessage = ({data}) => {
  const {requestId,nodes,edges,options} = data
  try { self.postMessage({requestId,result:computeGraphLayout3D(nodes,edges,options)}) }
  catch (error) { self.postMessage({requestId,error:error instanceof Error?error.message:String(error)}) }
}
