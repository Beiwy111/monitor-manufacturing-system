"""Real chat-entry -> SUP -> quality A2A acceptance; uses MES_TRACE_TOKEN or MES_TRACE_USER/PASSWORD."""
import argparse
import importlib.util
import json
from pathlib import Path
from urllib.parse import urlsplit

from playwright.sync_api import expect, sync_playwright

spec = importlib.util.spec_from_file_location("inspection_browser", Path(__file__).with_name("workbench-inspection-routing.browser.py"))
helper = importlib.util.module_from_spec(spec)
spec.loader.exec_module(helper)

QUERY = "请分析检验单 QI202611001 的质量异常。请由质量专家先初查，再请设备专家独立协查关联设备、报警和报工记录，最后由质量专家结合设备证据复核。区分已记录事实、可能原因和仍需现场验证的问题。"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--url', default='http://localhost:5173')
    parser.add_argument('--out', type=Path, required=True)
    args = parser.parse_args()
    assert urlsplit(args.url).hostname in ('localhost', '127.0.0.1', '::1')
    args.out.mkdir(parents=True, exist_ok=True)
    report = {}
    with sync_playwright() as pw:
        browser = pw.chromium.launch()
        page = browser.new_page(viewport={'width':1600, 'height':1100})
        errors, entries, production_requests = [], [], []
        page.on('pageerror', lambda error: errors.append(str(error)))
        page.on('request', lambda req: production_requests.append(req.url) if any(path in req.url for path in ('/assistant-v2/operations/', '/assistant-v2/tasks/stream')) else None)
        def response_seen(response):
            if response.url.endswith('/chat-entry'):
                entries.extend(json.loads(line) for line in response.text().splitlines() if line.strip())
        page.on('response', response_seen)
        page.add_init_script(helper.OBSERVE)
        try:
            helper.open_workbench(page, args.url.rstrip('/'))
            page.get_by_role('button', name='新对话', exact=True).click()
            result, conversation, metrics = helper.ask(page, QUERY, 'QUALITY', {
                'INSPECTION_HEADER', 'INSPECTION_EQUIPMENT', 'EQUIPMENT_ASSIST', 'QUALITY_REVIEW',
            })
            assert any(e.get('data', {}).get('route') == 'BUSINESS' for e in entries), entries
            assert not production_requests, production_requests
            assert result['qualityCollaboration']['state'] == 'COMPLETED'
            assert result['qualityInitialAnalysis']['agentId'] == 'QUALITY'
            assert len(set(result['resultRefs'])) == 3
            header = result['facts']['inspection_trace']['inspection'][0]
            assert header['inspection_no'] == 'QI202611001'
            assert result['scope']['inspectionNo'] == 'QI202611001'
            # The model may say “本单”; verify the actual bound, visible evidence rather than exact prose.
            article = page.locator('.workbench-message.assistant').last
            details = article.locator('summary').filter(has_text='数据依据').first
            if details.count(): details.click()
            expect(article.get_by_role('cell', name='QI202611001', exact=True).first).to_be_visible()
            assert not errors, errors
            report = {'conversation': conversation, 'runRef': result['runRef'], 'routes': entries,
                      'collaboration': result['qualityCollaboration'], 'resultRefs': result['resultRefs'],
                      'reply': result['reply'], 'inspection': header, 'metrics': metrics,
                      'productionRequests': production_requests, 'pageErrors': errors}
            print(json.dumps({'runRef': result['runRef'], 'state': result['qualityCollaboration']['state'],
                              'resultRefs': result['resultRefs'], 'routes': entries}, ensure_ascii=False), flush=True)
        finally:
            (args.out/'browser-result.json').write_text(json.dumps(report, ensure_ascii=False, indent=2), 'utf-8')
            (args.out/'browser-events.json').write_text(json.dumps(page.evaluate('window.capture || {}'), ensure_ascii=False, indent=2), 'utf-8')
            (args.out/'browser-page.txt').write_text(page.locator('body').inner_text(), 'utf-8')
            page.screenshot(path=str(args.out/'browser-page.png'), full_page=True)
            browser.close()


if __name__ == '__main__':
    main()
