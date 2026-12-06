import { layoutNeo4j } from './neo4jLayout.js'
self.onmessage=({data})=>{
  try{self.postMessage({request:data.request,result:layoutNeo4j(data.graph,data.aspect)})}
  catch{self.postMessage({request:data.request,error:true})}
}
