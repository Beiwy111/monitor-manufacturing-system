"""Real browser regression for overdue predicates and a follow-up constrained to displayed orders."""
import argparse
import importlib.util
import json
from decimal import Decimal
from pathlib import Path
from urllib.parse import urlsplit

from playwright.sync_api import sync_playwright

spec=importlib.util.spec_from_file_location('inspection_browser',Path(__file__).with_name('workbench-inspection-routing.browser.py'))
helper=importlib.util.module_from_spec(spec)
spec.loader.exec_module(helper)


def accepts_days(node, days):
    if node is None:return True
    if 'and' in node:return all(accepts_days(child,days) for child in node['and'])
    if 'or' in node:return any(accepts_days(child,days) for child in node['or'])
    if 'not' in node:return not accepts_days(node['not'],days)
    assert node['field'] in ('overdue_days','delivery_risk'),node
    actual=days if node['field']=='overdue_days' else 'OVERDUE' if days>0 else 'CLEAR'
    expected=node['value']; op=node['op']
    if op=='EQ':return actual==expected
    if op=='NE':return actual!=expected
    if op=='GT':return actual>expected
    if op=='GTE':return actual>=expected
    if op=='LT':return actual<expected
    if op=='LTE':return actual<=expected
    if op=='BETWEEN':return expected[0]<=actual<=expected[1]
    if op=='IN':return actual in expected
    raise AssertionError(node)


def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--url',default='http://localhost:5173')
    parser.add_argument('--out',type=Path,required=True)
    args=parser.parse_args()
    assert urlsplit(args.url).hostname in ('localhost','127.0.0.1','::1')
    args.out.mkdir(parents=True,exist_ok=True)
    report=[]
    with sync_playwright() as pw:
        browser=pw.chromium.launch()
        page=browser.new_page(viewport={'width':1600,'height':1100})
        errors=[]
        page.on('pageerror',lambda e:errors.append(str(e)))
        page.add_init_script(helper.OBSERVE)
        try:
            helper.open_workbench(page,args.url)
            page.get_by_role('button',name='新对话',exact=True).click()
            prior_ids=None
            for label,query,minimum in [('all','查询逾期订单',1),('seven','查询逾期7天以上的订单',7),('followup','其中哪些逾期超过30天',31)]:
                result,conversation,metrics=helper.ask(page,query,'ORDER',{'OVERVIEW_ORDER'})
                order=result['facts']['order']; overview=order['overview']; risks=order['crossOrderRisk']
                ids={str(row['record_id']) for row in overview['rows']}
                assert ids=={str(row['order_id']) for row in risks}
                assert overview['totalRecords']==len(ids)
                if 'deliveryCondition' in overview:
                    condition=overview['deliveryCondition']
                    assert condition['minimumDays']==minimum
                else:
                    condition=overview['appliedQuery']
                    assert condition['version']==1
                    if label=='followup':assert condition['mode']=='REFINE'
                    predicate=next(q['where'] for q in condition['queries'] if q['domain']=='ORDER')
                    assert accepts_days(predicate,minimum) and not accepts_days(predicate,minimum-1),predicate
                    assert all(Decimal(str(row['overdue_days']))>=minimum for row in overview['rows'])
                for row in risks:
                    assert row['risk_status']=='OVERDUE' and row['overdue_days']>=minimum
                    assert Decimal(str(row['remainingDeliveryQty']))>0
                if label=='followup':assert ids <= prior_ids
                prior_ids=ids
                assert not errors,errors
                record={'case':label,'query':query,'conversation':conversation,'runRef':result['runRef'],
                        'count':len(ids),'orderIds':sorted(ids),'metrics':metrics,'reply':result['reply'],
                        'condition':condition,'unknown':overview.get('unknownPredicateRecords',len(order.get('unknownDeliveryOrders',[])))}
                report.append(record)
                (args.out/(label+'-result.json')).write_text(json.dumps(result,ensure_ascii=False,indent=2),'utf-8')
                page.screenshot(path=str(args.out/(label+'.png')),full_page=True)
                print(json.dumps(record,ensure_ascii=True),flush=True)
        finally:
            (args.out/'summary.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),'utf-8')
            (args.out/'last-events.json').write_text(json.dumps(page.evaluate('window.capture || {}'),ensure_ascii=False,indent=2),'utf-8')
            (args.out/'last-page.txt').write_text(page.locator('body').inner_text(),'utf-8')
            page.screenshot(path=str(args.out/'last-page.png'),full_page=True)
            browser.close()


if __name__=='__main__':main()
