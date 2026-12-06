"""Read-only local DB/API and browser acceptance; never inserts business fixtures."""
from pathlib import Path
import json, os, time, yaml, pymysql, requests
from playwright.sync_api import sync_playwright

ROOT=Path(__file__).resolve().parents[2]
OUT=ROOT/'docs/screenshots/command-center'
OUT.mkdir(parents=True,exist_ok=True)
BASE='http://127.0.0.1:8088'
cfg=yaml.safe_load((ROOT/'backend/src/main/resources/application-local.yaml').read_text(encoding='utf-8')) or {}
ds=cfg.get('spring',{}).get('datasource',{})
db=pymysql.connect(host='localhost',user=ds.get('username','root'),password=ds.get('password') or os.environ.get('MYSQL_PASSWORD',''),database='display_manufacturing',charset='utf8mb4',cursorclass=pymysql.cursors.DictCursor)
with db.cursor() as q:
    q.execute("SELECT u.username,r.role_code FROM user u JOIN role r ON r.role_id=u.role_id WHERE u.status=1 AND r.role_code IN ('MANAGER','CUSTOMER') ORDER BY u.user_id")
    users=q.fetchall()
    q.execute("SELECT COUNT(*) n,SUM(order_amount) amount FROM customer_order WHERE audit_status NOT IN ('REJECTED','CANCELLED','CANCELED','CANCEL') OR audit_status IS NULL")
    expected=q.fetchone()
    q.execute("SELECT SUM(i.quantity) qty FROM customer_order_item i JOIN customer_order o ON o.order_id=i.order_id WHERE o.audit_status NOT IN ('REJECTED','CANCELLED','CANCELED','CANCEL') OR o.audit_status IS NULL")
    quantity=q.fetchone()['qty']
db.close()

def session(role):
    username=next(u['username'] for u in users if u['role_code']==role)
    # Existing documented local seed credentials; this test does not modify any account.
    result=requests.post(BASE+'/auth/login',json={'username':username,'password':os.environ.get('MES_SCREEN_TEST_PASSWORD','123456')},timeout=25).json()
    assert result.get('code')==200,'Local fixture login unavailable'
    token=result['data']['token']
    headers={'Authorization':'Bearer '+token}
    user=requests.get(BASE+'/auth/userInfo',headers=headers,timeout=25).json()['data']
    user['roleKey']=role.lower()
    user['dashboardPath']='/system/board' if role=='MANAGER' else '/customer/home'
    return token,user,headers

token,user,headers=session('MANAGER')
result=requests.get(BASE+'/mes/dashboard/command-center',headers=headers,timeout=45).json()
assert result.get('code')==200,result.get('message')
data=result['data']; s=data['summary']
print('API snapshot received and database assertions starting',flush=True)
assert s['orderCount']==expected['n']
assert float(s['amount'])==float(expected['amount'])
assert float(s['orderedQty'])==float(quantity)
assert {c['name'] for c in data['cities']} >= {'北京市','深圳市'}
assert requests.get(BASE+'/mes/dashboard/command-center',timeout=15).json()['code']==401
_,_,customer_headers=session('CUSTOMER')
assert requests.get(BASE+'/mes/dashboard/command-center',headers=customer_headers,timeout=15).json()['code']==403
report={'api':{'orderCount':s['orderCount'],'orderedQty':s['orderedQty'],'amount':s['amount'],'cityCount':s['cityCount'],'shippedQty':s['shippedQty'],'pendingShipQty':s['pendingShipQty'],'trainingOrderCount':s['trainingOrderCount']},'checks':['database totals match API','manager allowed','anonymous and customer denied'],'pageErrors':[]}

with sync_playwright() as p:
    browser=p.chromium.launch(headless=True,args=['--enable-webgl','--use-gl=angle','--use-angle=swiftshader','--enable-unsafe-swiftshader'])
    context=browser.new_context(viewport={'width':1920,'height':1080},device_scale_factor=1)
    context.add_init_script('sessionStorage.setItem("token",'+json.dumps(token)+');sessionStorage.setItem("userInfo",'+json.dumps(json.dumps(user,ensure_ascii=False))+');')
    page=context.new_page();page.on('pageerror',lambda e:report['pageErrors'].append(str(e)))
    page.goto('http://127.0.0.1:5173/production/command-center',wait_until='domcontentloaded',timeout=90000)
    try:
        page.wait_for_function("document.querySelectorAll('.cc-city').length >= 2",timeout=45000)
    except Exception:
        page.screenshot(path=str(OUT/'acceptance-failure.png'))
        print({'url':page.url,'body':page.locator('body').inner_text()[:500],'pageErrors':report['pageErrors']},flush=True)
        raise
    page.wait_for_selector('.command-scene__canvas canvas')
    page.wait_for_timeout(1800)
    assert int(page.locator('.command-scene__canvas').get_attribute('data-business-city-count'))==len(data['cities'])
    assert int(page.locator('.command-scene__canvas').get_attribute('data-business-connection-count'))==len(data['cities'])-1
    assert page.locator('.cc-city').count()==len(data['cities'])
    typography=page.locator('.cc-panel__heading h2').first.evaluate('(e)=>({family:getComputedStyle(e).fontFamily,weight:Number(getComputedStyle(e).fontWeight)})')
    assert 'Noto Sans SC Variable' in typography['family'] and typography['weight']>=600,typography
    report['checks'].append('all database cities and connections rendered; strong bundled Noto Sans SC headings')
    # The reference has six left-hand cards and a full-height, right-hand globe.
    # These geometry assertions catch the former small central globe regression.
    layout=page.evaluate("""() => {
      const board=document.querySelector('.cc-artboard').getBoundingClientRect();
      const panels=[...document.querySelectorAll('.cc-data-grid > .cc-panel')].map(e=>e.getBoundingClientRect());
      const world=document.querySelector('.cc-world-stage').getBoundingClientRect();
      return {panels:panels.length,leftRatio:Math.max(...panels.map(p=>p.right-board.left))/board.width,worldRatio:world.height/board.height,width:board.width,height:board.height};
    }""")
    assert layout['panels']==6
    assert .47 < layout['leftRatio'] < .50
    assert layout['worldRatio'] > .98
    assert page.get_by_role('menuitem',name='智能制造运营大屏',exact=True).count()==1
    page.locator('.command-center').screenshot(path=str(OUT/'globe-desktop.png'))
    page.get_by_role('button',name='全屏展示大屏',exact=True).click()
    page.wait_for_function('Boolean(document.fullscreenElement)')
    page.wait_for_function("document.querySelector('.command-scene__canvas')?.dataset.textureReady === 'true'")
    page.get_by_role('button',name='暂停地球动态效果',exact=True).click()
    page.wait_for_function("document.querySelector('.command-scene__canvas')?.dataset.animationState === 'user-paused'")
    page.get_by_role('button',name='继续地球动态效果',exact=True).click()
    page.wait_for_function("document.querySelector('.command-scene__canvas')?.dataset.animationState === 'running'")
    page.get_by_role('button',name='重置三维视角',exact=True).click()
    page.wait_for_timeout(500)
    page.screenshot(path=str(OUT/'globe-fullscreen.png'))
    assert page.locator('.command-scene__canvas').get_attribute('data-globe-layout')=='population-reference'
    assert page.locator('.command-scene__canvas').get_attribute('data-projection')=='orthographic'
    assert float(page.locator('.command-scene__canvas').get_attribute('data-projected-globe-diameter'))/1200 > .90
    report['checks'].append('reference proportions: six left cards, full-artboard orthographic globe')
    report['checks'].append('header pause/resume and reference diamond reset work with real globe')
    report['checks'].append('desktop globe and fullscreen')
    page.get_by_role('button',name='中国地图',exact=True).click();page.wait_for_selector('.business-map canvas');page.wait_for_timeout(600)
    page.locator('.cc-city').filter(has_text='北京市').click()
    assert page.locator('.cc-order-panel h2').inner_text()=='北京市 · 关联订单'
    assert '深圳' not in page.locator('.cc-order-panel').inner_text()
    page.screenshot(path=str(OUT/'china-fullscreen.png'))
    report['checks'].append('flat map and Beijing order filter')
    page.get_by_role('button',name='工厂产线全景',exact=True).click();page.wait_for_selector('.command-scene__canvas canvas');page.wait_for_timeout(1000)
    factory_size=page.evaluate("""() => {const h=document.querySelector('.command-scene__canvas').getBoundingClientRect(),c=document.querySelector('.command-scene__canvas canvas').getBoundingClientRect();return {host:[h.width,h.height],canvas:[c.width,c.height]}}""")
    assert all(abs(h-c)<1 for h,c in zip(factory_size['host'],factory_size['canvas'])),factory_size
    page.screenshot(path=str(OUT/'factory-fullscreen.png'))
    page.locator('.cc-stage').filter(has_text='整机组装').click()
    assert page.locator('.cc-selection').is_visible()
    page.get_by_role('button',name='关闭车间详情',exact=True).click()
    report['checks'].append('factory scene and production-stage selection')
    # Repeated view changes must leave just one active canvas in the hero.
    for _ in range(2):
        page.get_by_role('button',name='全国业务分布',exact=True).click();page.wait_for_selector('.command-scene__canvas canvas')
        page.get_by_role('button',name='工厂产线全景',exact=True).click();page.wait_for_selector('.command-scene__canvas canvas')
    assert page.locator('.cc-hero canvas').count()==1
    page.get_by_role('button',name='退出大屏全屏',exact=True).click()
    page.set_viewport_size({'width':1366,'height':768});page.get_by_role('button',name='全国业务分布',exact=True).click();page.wait_for_timeout(800)
    page.screenshot(path=str(OUT/'globe-laptop.png'))
    assert page.evaluate('document.documentElement.scrollWidth <= innerWidth')
    report['checks'].append('laptop layout has no horizontal overflow; repeated views keep one hero canvas')
    page.get_by_role('button',name='工厂产线全景',exact=True).click();page.wait_for_selector('.command-scene__canvas canvas');page.wait_for_timeout(500)
    factory_size=page.evaluate("""() => {const h=document.querySelector('.command-scene__canvas').getBoundingClientRect(),c=document.querySelector('.command-scene__canvas canvas').getBoundingClientRect();return {host:[h.width,h.height],canvas:[c.width,c.height]}}""")
    assert all(abs(h-c)<1 for h,c in zip(factory_size['host'],factory_size['canvas'])),factory_size
    page.screenshot(path=str(OUT/'factory-laptop.png'))
    page.get_by_role('button',name='全国业务分布',exact=True).click();page.wait_for_selector('.command-scene__canvas canvas')
    report['checks'].append('factory canvas fills scaled artboard at desktop and laptop sizes')
    # Explicitly test stale-error handling without changing the real database.
    page.route('**/api/mes/dashboard/command-center',lambda route:route.abort())
    page.get_by_role('button',name='刷新大屏数据',exact=True).click();page.wait_for_selector('.cc-alert')
    assert '上次成功快照' in page.locator('.cc-alert').inner_text()
    assert str(expected['n']) in page.locator('.cc-kpis').inner_text()
    page.unroute('**/api/mes/dashboard/command-center');page.get_by_role('button',name='重新同步',exact=True).click();page.wait_for_selector('.cc-alert',state='detached')
    report['checks'].append('network error preserves last successful business snapshot and retry recovers')
    empty={'code':200,'data':{'summary':{'orderCount':0,'customerCount':0,'cityCount':0},'cities':[],'recentOrders':[],'monthlyOrders':[],'production':{'productionOverview':{'workshops':[],'summary':{}}},'refreshTime':'2026-11-29T20:00:00+08:00'}}
    page.route('**/api/mes/dashboard/command-center',lambda route:route.fulfill(json=empty))
    page.get_by_role('button',name='刷新大屏数据',exact=True).click();page.wait_for_selector('.cc-city',state='detached')
    assert '暂无可定位' in page.locator('.cc-region-panel').inner_text()
    assert '暂无订单' in page.locator('.cc-order-panel').inner_text()
    report['checks'].append('empty database shows explicit zero and empty states')
    fallback=context.new_page();fallback.add_init_script("const original=HTMLCanvasElement.prototype.getContext;HTMLCanvasElement.prototype.getContext=function(type,...args){if(type==='webgl'||type==='webgl2'||type==='experimental-webgl')return null;return original.call(this,type,...args)}")
    fallback.goto('http://127.0.0.1:5173/production/command-center',wait_until='domcontentloaded')
    fallback.wait_for_selector('.command-scene__error');fallback.get_by_role('button',name='切换中国地图',exact=True).click();fallback.wait_for_selector('.business-map canvas')
    report['checks'].append('WebGL unavailable still permits China map')
    fallback.close();browser.close()
assert not report['pageErrors'],report['pageErrors']
report['passed']=True
(OUT/'verification.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf-8')
print(json.dumps({'passed':True,'checks':len(report['checks']),'api':report['api']},ensure_ascii=True))
