// A small representative batch, not every new chunk, enters the bounded view.
export function incrementalPriorityIds(nodes, addedIds, importance={}, mode='hybrid') {
 const added=new Set(addedIds||[]), eligible=nodes.filter(n=>added.has(n.id))
 const groups=mode==='graph'?[['entity','concept'],['relation'],['tag']]:mode==='rag'?[['document'],['chunk','vector']]:[['document'],['entity','concept'],['chunk','vector'],['relation'],['tag']]
 const result=[]
 for(const types of groups){
  const quota=types.includes('document')?2:types.includes('entity')?6:4
  const candidates=eligible.filter(n=>types.includes(n.type)).sort((a,b)=>(importance[b.id]?.score||0)-(importance[a.id]?.score||0)||String(a.id).localeCompare(String(b.id)))
  result.push(...candidates.slice(0,quota).map(n=>n.id))
 }
 return result.slice(0,16)
}
