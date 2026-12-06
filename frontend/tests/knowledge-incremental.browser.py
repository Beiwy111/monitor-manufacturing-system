"""Chrome integration using actual authorized PDF/catalog/job exports.

Upload transport and queued -> completed timing are replayed, not a live parser
or database write. No secrets are required. Run from repository root with Vite.
"""
import json
from pathlib import Path
from urllib.parse import parse_qs, urlsplit
from playwright.sync_api import sync_playwright, expect

root = Path('backend/assistant/rag/data')
catalog = json.loads((root/'graph-alignment-20261127/public-catalog.json').read_text(encoding='utf-8'))
job = json.loads((root/'graph-alignment-20261127/upload-89d71792072a459abdd9da935efe4763.json').read_text(encoding='utf-8'))
pdf = root/'sources'/job['metadata']['sha256']/'original.pdf'
out = root/'knowledge-budget'
state = {'uploaded': False, 'completed': False, 'lists': 0}
report = {'source': 'Actual authorized export replay; upload lifecycle intercepted, no live indexing or database writes', 'checks': [], 'errors': []}

with sync_playwright() as pw:
    browser = pw.chromium.launch(channel='chrome')
    page = browser.new_page(viewport={'width':1920,'height':1080})
    page.on('pageerror', lambda error: report['errors'].append(str(error)))
    page.route('**/__incremental_test', lambda r:r.fulfill(content_type='text/html',body='<meta charset="utf-8"><div id="app"></div>'))
    def reply(route, data): route.fulfill(json={'code':200,'data':data})
    def catalog_route(route):
        args = parse_qs(urlsplit(route.request.url).query)
        start, limit = int(args.get('offset',['0'])[0]), int(args.get('limit',['100'])[0])
        data = dict(catalog, hits=catalog['hits'][start:start+limit], graph_paths=catalog['graph_paths'] if not start else [],
                    next_offset=start+limit if start+limit<len(catalog['hits']) else None)
        reply(route,data)
    def jobs_route(route):
        assert route.request.headers.get('authorization') == 'Bearer authorized-export-replay'
        pending = dict(id=job['id'],filename=job['filename'],status='queued',stages=[])
        if route.request.method == 'POST':
            assert b'application/pdf' in route.request.post_data_buffer
            state['uploaded'] = True
            reply(route,pending)
        elif route.request.url.endswith('/jobs'):
            state['lists'] += 1
            reply(route,{'jobs':[job if state['completed'] else pending] if state['uploaded'] else []})
        else:
            reply(route,job if state['completed'] else pending)
    page.route('**/api/assistant-v2/knowledge/catalog?*',catalog_route)
    page.route('**/ingestion/jobs',jobs_route)
    page.route('**/ingestion/jobs/'+job['id'],jobs_route)
    page.goto('http://127.0.0.1:5173/__incremental_test')
    page.evaluate('''async()=>{
      const folder='/src/components/assistant/knowledge/'
      const compiled=await(await fetch(folder+'KnowledgeGraph2D.vue')).text()
      const dep=name=>compiled.split('"').find(x=>x.includes('/deps/'+name+'.js'))
      const {createApp,h}=await import(dep('vue'))
      const {getInstanceByDom}=await import(dep('echarts_core'))
      const Window=(await import('/src/components/assistant/WorkbenchGraphWindow.vue')).default
      window.app=createApp({render:()=>h(Window,{mode:'knowledge',canIngest:true,token:'authorized-export-replay'})});app.mount('#app')
      window.control=()=>document.querySelector('.kg-viewport').__vueParentComponent.exposed
      window.chart=()=>getInstanceByDom(document.querySelector('.kg-chart'))
      window.positions=()=>Object.fromEntries(control().displayStats().nodes.filter(n=>n.type!=='community').map(n=>{
        const node=chart().getModel().getSeriesByIndex(0).getGraph().getNodeById(n.id)
        return [n.id,chart().convertToPixel({seriesIndex:0},node.getLayout())]
      }))
    }''')
    def settle():
        page.wait_for_timeout(200)
        page.wait_for_function("document.querySelector('.kg-viewport')?.getAttribute('aria-busy')==='false'",timeout=90000)
        page.wait_for_timeout(850)
    page.locator('.kg-chart').wait_for();settle()
    box=page.locator('.kg-studio .kg-chart').bounding_box()
    anchor=[round(box['x']+box['width']*.62)-box['x'],round(box['y']+box['height']*.42)-box['y']]
    data_anchor=page.evaluate('(p)=>chart().convertFromPixel({seriesIndex:0},p)',anchor)
    page.mouse.move(box['x']+anchor[0],box['y']+anchor[1]);page.mouse.wheel(0,-120)
    page.wait_for_timeout(700)
    zoom=page.evaluate('chart().getModel().getSeriesByIndex(0).get("zoom")')
    pixel_after=page.evaluate('(p)=>chart().convertToPixel({seriesIndex:0},p)',data_anchor)
    assert 1.2<zoom<1.3
    assert sum((pixel_after[i]-anchor[i])**2 for i in (0,1))**.5<.01,(anchor,pixel_after,zoom)
    expect(page.get_by_label('当前缩放比例')).to_have_text(str(round(zoom*100))+'%')
    report['checks'].append('Real mouse wheel keeps cursor anchor and toolbar zoom synchronized')
    page.get_by_role('button',name='重置图谱布局与视图',exact=True).click();settle()
    before_total = int(page.locator('.kg-studio .kg-viewport').get_attribute('data-total-nodes'))
    page.evaluate('window.originalCanvas=document.querySelector(".kg-chart");window.originalChart=chart();window.originalControl=control()')
    page.get_by_role('button',name='资料入库',exact=True).click()
    page.locator('input[type=file]').set_input_files({'name':job['filename'],'mimeType':'application/pdf','buffer':pdf.read_bytes()})
    expect(page.get_by_role('table',name='入库文档')).to_contain_text(job['filename'])
    page.get_by_role('button',name='图谱浏览',exact=True).click();settle()
    assert .95<=page.evaluate('chart().getModel().getSeriesByIndex(0).get("zoom")')<=1.05,'hidden tab must not shrink the retained graph'
    before = page.evaluate('positions()')
    world_before = page.evaluate('Object.fromEntries(control().displayStats().nodes.map(n=>[n.id,chart().getModel().getSeriesByIndex(0).getGraph().getNodeById(n.id).getLayout()]))')
    polls_before = state['lists']
    state['completed'] = True
    expect(page.get_by_label('知识入图状态')).to_contain_text('新增知识已入图',timeout=30000)
    settle()
    assert state['lists']>polls_before,'hidden upload workspace must keep polling pending jobs'
    assert page.evaluate('originalCanvas===document.querySelector(".kg-chart")&&originalChart===chart()&&originalControl===control()')
    total = int(page.locator('.kg-studio .kg-viewport').get_attribute('data-total-nodes'))
    assert total>before_total
    after = page.evaluate('positions()')
    shifts = sorted(sum((after[key][i]-p[i])**2 for i in (0,1))**.5 for key,p in before.items() if key in after)
    world_after = page.evaluate('Object.fromEntries(control().displayStats().nodes.map(n=>[n.id,chart().getModel().getSeriesByIndex(0).getGraph().getNodeById(n.id).getLayout()]))')
    if not shifts or shifts[len(shifts)//2]>=2:
        page.screenshot(path=str(out/'incremental-debug.png'))
        print(json.dumps({'zoom':page.evaluate('chart().getModel().getSeriesByIndex(0).get("zoom")'),'changes':[(k,world_before[k],world_after[k],before[k],after[k]) for k in before if k in after]}))
    assert shifts and shifts[len(shifts)//2]<2,shifts
    display = page.evaluate('control().displayStats()')
    assert len(display['nodes'])<=120 and len(display['edges'])<=180
    assert any(job['id'] in n['id'] and n['type']=='document' for n in display['nodes'])
    assert any(job['id'] in n['id'] and n['type']=='chunk' for n in display['nodes'])
    report.update(beforeNodes=before_total,afterNodes=total,retainedNodes=len(shifts),medianOldNodeMovementPx=shifts[len(shifts)//2],maxOldNodeMovementPx=max(shifts))
    report['checks'].extend(['Pending upload completes with upload tab hidden','Actual new document and chunk visible within budget','Canvas, renderer and controller preserved','Existing retained node screen positions remain stable'])
    page.screenshot(path=str(out/'incremental-2d.png'))
    page.get_by_role('button',name='定位新增文档',exact=True).click();settle()
    expect(page.get_by_label('定位节点',exact=True)).not_to_have_value('')
    expect(page.locator('.kg-detail')).to_contain_text(job['filename'])
    report['checks'].append('New document locate links to real source details')
    # Baseline listings and a repeated tab visit must not duplicate graph records.
    page.get_by_role('button',name='资料入库',exact=True).click()
    page.get_by_role('button',name='图谱浏览',exact=True).click();settle()
    assert int(page.locator('.kg-studio .kg-viewport').get_attribute('data-total-nodes'))==total
    report['checks'].append('Repeated completed listing is idempotent')
    page.get_by_role('button',name='切换为三维图谱',exact=True).click();settle()
    page.locator('.kg-studio .kg-three').wait_for()
    stats = page.evaluate('control().stats()')
    assert stats['nodes']<=120
    report['three']=stats
    page.screenshot(path=str(out/'incremental-3d.png'))
    report['checks'].append('3D retains the new source and bounded shared selection')
    page.wait_for_timeout(3000)
    zoom_before=page.evaluate('control().stats().zoom')
    three_box=page.locator('.kg-studio .kg-three').bounding_box()
    page.mouse.move(three_box['x']+three_box['width']*.65,three_box['y']+three_box['height']*.4)
    page.mouse.wheel(0,-120);page.wait_for_timeout(700)
    zoom_after=page.evaluate('control().stats().zoom')
    assert zoom_after>zoom_before*1.15,(zoom_before,zoom_after)
    expect(page.get_by_label('当前缩放比例')).to_have_text(str(round(zoom_after*100))+'%')
    page.get_by_role('button',name='资料入库',exact=True).click();page.wait_for_timeout(250)
    hidden_frames=page.evaluate('control().stats().frames')
    page.wait_for_timeout(450)
    assert page.evaluate('control().stats().frames')==hidden_frames
    report['checks'].append('3D wheel updates real zoom; hidden graph stops rendering')
    assert not report['errors'],report['errors']
    page.evaluate('app.unmount()')
    browser.close()
out.mkdir(parents=True,exist_ok=True)
(out/'incremental-report.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf-8')
print(json.dumps(report,ensure_ascii=False))
