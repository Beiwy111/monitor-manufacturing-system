// Only post-process sanitized Markdown and exact, verified source IDs.
export function linkKnowledgeCitations(html,sources,document) {
 if(!sources?.length||!document)return html
 const root=document.createElement('div');root.innerHTML=html
 const byId=new Map(sources.filter(s=>/^S\d+$/.test(s.id)&&s.ref).map(s=>[s.id,s]))
 const walker=document.createTreeWalker(root,4),texts=[]
 while(walker.nextNode())if(!walker.currentNode.parentElement.closest('pre,code,a,button'))texts.push(walker.currentNode)
 for(const text of texts){
  const expression=/\[(S\d+)\]/g,matches=[...text.textContent.matchAll(expression)]
  if(!matches.some(m=>byId.has(m[1])))continue
  const fragment=document.createDocumentFragment();let start=0
  for(const match of matches){
   const source=byId.get(match[1]);if(!source)continue
   fragment.append(document.createTextNode(text.textContent.slice(start,match.index)))
   const button=document.createElement('button')
   button.type='button';button.className='knowledge-citation';button.dataset.knowledgeRef=source.ref;button.textContent=match[0]
   button.setAttribute('aria-label','在知识图谱中查看 '+source.title)
   fragment.append(button);start=match.index+match[0].length
  }
  fragment.append(document.createTextNode(text.textContent.slice(start)));text.replaceWith(fragment)
 }
 return root.innerHTML
}

