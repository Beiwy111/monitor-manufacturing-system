"""Real Chrome pointer/raycast checks against authorized catalog/PCA exports.

Run from repository root with Vite on 5173. Inputs contain real public records;
this test never fabricates a graph or projection and makes no business writes.
Override the exports with --catalog / --semantic when validating another release.
"""
import argparse
import json
from pathlib import Path

from playwright.sync_api import sync_playwright

parser = argparse.ArgumentParser()
parser.add_argument('--catalog', type=Path, default=Path('.playwright-mcp/3d-real-catalog.json'))
parser.add_argument('--semantic', type=Path, default=Path('backend/assistant/rag/data/semantic-space-verification/semantic-space-public.json'))
args = parser.parse_args()
if not args.catalog.is_file() or not args.semantic.is_file():
    raise SystemExit('Export the authorized public catalog and semantic-space response before running this real-data test.')
data = {'catalog': json.loads(args.catalog.read_text(encoding='utf-8')),
        'semantic': json.loads(args.semantic.read_text(encoding='utf-8'))}
assert data['catalog']['hits'] and data['semantic']['points'], 'Actual source data is required'
out = Path('backend/assistant/rag/data/knowledge-space-renderer')
out.mkdir(parents=True, exist_ok=True)
report = {'checks': [], 'errors': []}

with sync_playwright() as pw:
    browser = pw.chromium.launch(channel='chrome')
    page = browser.new_page(viewport={'width': 1180, 'height': 820}, device_scale_factor=1)
    page.on('pageerror', lambda error: report['errors'].append(str(error)))
    page.on('console', lambda event: report['errors'].append(event.text)
            if event.type == 'error' and ('THREE' in event.text or 'WebGL' in event.text) else None)
    page.route('**/__knowledge_pointer_test', lambda route: route.fulfill(content_type='text/html', body='''
      <!doctype html><html><body style="margin:0;background:#fafcfe">
      <div id="space" style="position:relative;width:1180px;height:820px">
      <canvas id="labels" style="position:absolute;inset:0;width:100%;height:100%;pointer-events:none"></canvas>
      </div></body></html>'''))
    page.goto('http://127.0.0.1:5173/__knowledge_pointer_test')
    page.evaluate('''async data => {
      const folder='/src/components/assistant/knowledge/'
      const [{KnowledgeSpaceScene},{knowledgeGraph},{verifiedPublicRecords},{computeGraphLayout3D}]=await Promise.all([
        import(folder+'space/scene.js'),import('/src/utils/workbenchGraph.js'),
        import('/src/utils/workbenchEvidence.js'),import(folder+'graphLayout3D.js')])
      const graph=knowledgeGraph([verifiedPublicRecords(data.catalog,true,true)])
      const layout=computeGraphLayout3D(graph.nodes,graph.edges,{}),degrees={}
      for(const edge of graph.edges){degrees[edge.from]=(degrees[edge.from]||0)+1;degrees[edge.to]=(degrees[edge.to]||0)+1}
      window.selections=[];window.hovered='';window.selected=''
      window.scene=new KnowledgeSpaceScene(document.querySelector('#space'),document.querySelector('#labels'),{
        onSelect:id=>{window.selected=id;window.selections.push(id);scene.setInteraction({selected:id})},
        onHover:value=>window.hovered=value?.node.id||'',reduced:()=>false})
      window.options={graph,network:{positions3d:layout.positions,bounds3d:layout.bounds,degrees,membership:{}},
        semanticSpace:{...data.semantic,sourcePointCount:data.semantic.points.length},visualMode:'graph3d',trace:{},path:[],depth:1}
      scene.setData(options)
      window.project=id=>{const point=scene.records.get(id).position.clone().project(scene.camera);return {id,x:(point.x*.5+.5)*1180,y:(-point.y*.5+.5)*820,z:point.z}}
      window.showMode=mode=>{window.selected='';window.hovered='';scene.hover='';scene.setData({...options,visualMode:mode,selected:''})}
      window.documentId=graph.nodes.find(node=>node.type==='document').id
    }''', data)
    page.wait_for_function('scene.stats().frames>1 && !scene.morphing && !scene.cameraMotion.motion', timeout=20000)
    report['data'] = page.evaluate('({nodes:options.graph.nodes.length,chunks:options.semanticSpace.points.length})')
    renderer_id = page.evaluate('scene.stats().rendererId')

    page.evaluate('scene.focus(documentId)')
    page.wait_for_function('!scene.cameraMotion.motion', timeout=10000)
    point = page.evaluate('project(documentId)')
    assert 0 < point['x'] < 1180 and 0 < point['y'] < 820
    page.mouse.move(point['x'], point['y'])
    page.wait_for_function('hovered===documentId')
    page.mouse.click(point['x'], point['y'])
    assert page.evaluate('selected===documentId'), page.evaluate('({selected,documentId})')
    report['checks'].append('Real projected document receives exact pointer hover and click identity')
    report['documentId'] = point['id']
    page.screenshot(path=str(out/'document-pointer.png'))

    page.evaluate("showMode('galaxy')")
    page.wait_for_function('!scene.morphing && !scene.cameraMotion.motion', timeout=20000)
    point = page.evaluate('''() => {
      const points=[...scene.records.values()].filter(record=>record.wanted&&record.node.type==='chunk').map(record=>project(record.node.id))
      return points.filter(point=>point.x>60&&point.x<1120&&point.y>60&&point.y<760&&point.z>-1&&point.z<1)
        .find(point=>points.every(other=>other.id===point.id||Math.hypot(point.x-other.x,point.y-other.y)>13))
    }''')
    assert point, 'At least one isolated visible actual projected chunk is required'
    page.mouse.move(point['x'], point['y'])
    page.wait_for_function('(id)=>hovered===id', arg=point['id'])
    page.mouse.click(point['x'], point['y'])
    assert page.evaluate('selected') == point['id']
    report['checks'].append('Real PCA chunk receives exact GPU Points hover/click identity')
    report['galaxyChunkId'] = point['id']
    page.screenshot(path=str(out/'galaxy-pointer.png'))

    page.evaluate("showMode('landscape')")
    page.wait_for_function('!scene.morphing && !scene.cameraMotion.motion && scene.terrainOpacity>.99', timeout=20000)
    # Independently raycast the real mesh at an area away from point glyphs. The
    # production pointer handler must resolve that surface hit to a source chunk.
    sample = page.evaluate('''() => {
      const ray=scene.raycaster.clone?scene.raycaster.clone():new scene.raycaster.constructor()
      const points=[...scene.records.values()].filter(record=>record.wanted&&record.node.type==='chunk')
      const projected=points.map(record=>project(record.node.id))
      for(let y=130;y<720;y+=11)for(let x=130;x<1050;x+=11){
        if(projected.some(point=>Math.hypot(point.x-x,point.y-y)<16))continue
        const pointer=scene.pointer.clone().set(x/1180*2-1,-y/820*2+1);ray.setFromCamera(pointer,scene.camera)
        const surface=ray.intersectObject(scene.terrain,false)[0];if(!surface)continue
        let nearest=null,distance=Infinity
        for(const record of points){const value=(record.position.x-surface.point.x)**2+(record.position.z-surface.point.z)**2;if(value<distance){nearest=record;distance=value}}
        if(nearest&&distance<1600)return {x,y,id:nearest.node.id,distance:Math.sqrt(distance),surface:surface.point.toArray()}
      }
      return null
    }''')
    assert sample, 'A visible KDE surface area near an actual source chunk is required'
    page.mouse.move(sample['x'], sample['y'])
    page.wait_for_function('(id)=>hovered===id', arg=sample['id'])
    page.mouse.click(sample['x'], sample['y'])
    assert page.evaluate('selected') == sample['id']
    assert page.evaluate('(id)=>options.semanticSpace.points.some(point=>point.id===id)', sample['id'])
    report['checks'].append('Actual KDE terrain area raycast selects nearest visible source chunk')
    report['terrainSample'] = sample
    page.screenshot(path=str(out/'terrain-pointer.png'))

    page.evaluate("showMode('graph3d')")
    page.wait_for_function('!scene.morphing && !scene.cameraMotion.motion', timeout=20000)
    page.evaluate('scene.focus(documentId)')
    assert page.evaluate('!!scene.cameraMotion.motion')
    before = page.evaluate('selections.length')
    page.mouse.move(570, 400)
    page.mouse.down()
    page.mouse.move(730, 480, steps=12)
    page.mouse.up()
    assert page.evaluate('scene.cameraMotion.motion===null')
    target = page.evaluate('scene.controls.target.toArray()')
    page.wait_for_timeout(1000)
    assert page.evaluate('scene.controls.target.toArray()') == target
    assert page.evaluate('selections.length') == before, 'Orbit drag must not emit a click'
    report['checks'].append('Real pointer orbit cancels an active camera flight without false selection or resumed auto motion')

    page.mouse.click(15, 15)
    assert page.evaluate('selected') == ''
    page.wait_for_function('!scene.cameraMotion.motion', timeout=10000)
    report['checks'].append('Blank pointer click clears selected identity and smoothly resets view')
    assert page.evaluate('scene.stats().rendererId') == renderer_id
    report['checks'].append('All pointer checks use the same WebGL renderer across graph/galaxy/landscape')
    report['render'] = page.evaluate('scene.stats()')
    page.evaluate('scene.dispose()')
    report['disposed'] = page.evaluate('scene.renderer.info.memory')
    # Three r185 MeshStandardMaterial owns one shared 16x16 DFG lookup texture.
    # Scene resources must reach zero; the renderer also releases its GL context.
    assert report['disposed']['geometries'] == 0 and report['disposed']['textures'] <= 1
    page.wait_for_function('scene.renderer.getContext().isContextLost()')
    assert page.locator('canvas[data-knowledge-renderer]').count() == 0
    browser.close()

(out/'browser-report.json').write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding='utf-8')
print(json.dumps(report, ensure_ascii=False))
assert not report['errors'], report['errors']
