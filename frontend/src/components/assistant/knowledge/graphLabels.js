const intersects=(a,b,gap=0)=>a.x<b.x+b.width+gap&&a.x+a.width+gap>b.x&&a.y<b.y+b.height+gap&&a.y+a.height+gap>b.y
const genericRelation=/^(共现|相关|关联|关系|包含|支持|提及|主语|宾语|co[- ]?occurs?|co[- ]?occurrence|related(?: to)?|relation(?:ship)?|uses?)$/i

export function graphLabelEligible(node,importance={},state={}) {
 return node.type!=='relation'||!genericRelation.test(String(node.label||'').trim())||
  state.selected===node.id||state.hover===node.id||!!importance.search||!!importance.retrieval
}

export function graphLabelText(node) {
 const label=String(node.label||node.title||'')
 if(node.type!=='community'||!node.count)return label
 const suffix=` +${node.count}`,name=Array.from(label.replace(/\s*\+\d+$/,'')),limit=Math.max(2,20-suffix.length)
 return (name.length>limit?name.slice(0,limit-1).join('')+'…':name.join(''))+suffix
}

// Interaction flags and bridge metadata are display ranking, never retrieval scores.
export function graphLabelPriority(node, importance={}, state={}) {
 const interaction=state.selected===node.id?100000:state.hover===node.id?90000:importance.search?70000:importance.retrieval?60000:state.active?.has(node.id)?40000:0
 return interaction+
  (importance.bridge?2000+Math.min(1,importance.bridgeScore||0)*100:0)+
  (importance.representative?600:0)+(node.type==='community'?3500:node.type==='entity'||node.type==='concept'?900:node.type==='document'?700:0)+Math.min(1,importance.score||0)*200
}

/** Deterministic screen-space placement shared by Canvas 2D and projected 3D.
 * High priority chooses first; even selected labels must fit without overlap.
 * Node obstacles include unlabeled nodes so text cannot cover another glyph.
 */
export function placeGraphLabels(candidates,{width,height,measure,maxLabels=36,padding=5}={}) {
 const visible=candidates.filter(p=>Number.isFinite(p.x)&&Number.isFinite(p.y)&&p.x>=0&&p.x<=width&&p.y>=0&&p.y<=height)
 const obstacles=visible.map(p=>({x:p.x-(p.radius||0),y:p.y-(p.radius||0),width:(p.radius||0)*2,height:(p.radius||0)*2}))
 const ordered=visible.filter(p=>p.text&&p.eligible!==false).sort((a,b)=>(b.priority||0)-(a.priority||0)||String(a.id).localeCompare(String(b.id)))
 const placed=[]
 for(const item of ordered){
  if(placed.length>=maxLabels)break
  const text=Array.from(item.text).slice(0,20).join('')+(Array.from(item.text).length>20?'…':''),subtitle=item.subtitle||''
  const w=Math.max(measure(text),subtitle?measure(subtitle):0)+padding*2,h=subtitle?34:20,r=(item.radius||0)+5
  const slots=(item.offsets||[r]).flatMap(offset=>[[item.x-w/2,item.y+offset],[item.x-w/2,item.y-offset-h],[item.x+offset,item.y-h/2],[item.x-offset-w,item.y-h/2]])
  for(const [x,y]of slots){
   const rect={x,y,width:w,height:h}
   if(x<padding||y<padding||x+w>width-padding||y+h>height-padding)continue
   if(placed.some(other=>intersects(rect,other,3))||obstacles.some(other=>intersects(rect,other,2)))continue
   placed.push({...item,...rect,text,subtitle});break
  }
 }
 return placed
}
