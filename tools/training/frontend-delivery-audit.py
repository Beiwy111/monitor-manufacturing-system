"""Measure real Nginx compression/cache headers and native page navigation (single sample)."""
import argparse,csv,json,re
from pathlib import Path
import requests
from playwright.sync_api import sync_playwright
def main():
    p=argparse.ArgumentParser();p.add_argument('--stage',type=Path,required=True);p.add_argument('--accounts',type=Path,required=True);a=p.parse_args();assert json.loads((a.stage/'stack-private.json').read_text())['project']=='mes-training-20261130';base='http://127.0.0.1:28090';index=requests.get(base,timeout=10);assert 'no-cache' in index.headers['Cache-Control'];asset=re.search(r'<script[^>]+src="([^"]+)"',index.text)[1];sizes={}
    for encoding in ['identity','gzip']:
        r=requests.get(base+asset,headers={'Accept-Encoding':encoding},stream=True,timeout=15);sizes[encoding]=len(r.raw.read(decode_content=False));assert r.status_code==200 and 'immutable' in r.headers['Cache-Control'];r.close()
    assert sizes['gzip']<sizes['identity'];password=next(r['password'] for r in csv.DictReader(a.accounts.open(encoding='utf-8-sig')) if r['username']=='admin');report={'asset':asset,'wireBytes':sizes,'indexNoCache':True,'versionedAssetsImmutable':True,'navigation':{},'pageErrors':[]}
    with sync_playwright() as p:
        browser=p.chromium.launch(headless=True);page=browser.new_page(viewport={'width':1440,'height':1000});page.on('pageerror',lambda e:report['pageErrors'].append(str(e)));page.goto(base+'/login');page.get_by_placeholder('用户名',exact=True).fill('li_manager');page.get_by_placeholder('密码',exact=True).fill(password);page.locator('button[type=submit]').click();page.wait_for_function("!!sessionStorage.getItem('token')&&!location.pathname.includes('login')");page.goto(base+'/system/board',wait_until='networkidle');page.wait_for_timeout(1200)
        report['navigation']=page.evaluate("()=>{const n=performance.getEntriesByType('navigation')[0];return {domContentLoadedMs:n.domContentLoadedEventEnd,loadEventMs:n.loadEventEnd,transferBytes:n.transferSize,resourceTransferBytes:performance.getEntriesByType('resource').reduce((s,r)=>s+r.transferSize,0),firstContentfulPaintMs:performance.getEntriesByType('paint').find(p=>p.name==='first-contentful-paint')?.startTime||null}}")
        page.screenshot(path=str(a.stage/'checks/task12-board.png'),full_page=True);browser.close()
    report['success']=not report['pageErrors'];report['limitations']='One local browser navigation with warm server; not cold-cache public-cloud UX or capacity measurement.';(a.stage/'checks/task12-frontend-delivery.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf8');print(json.dumps(report));return 0 if report['success'] else 1
if __name__=='__main__':raise SystemExit(main())
