"""Real follow-up: refine a displayed order set, then replace a condition without losing others."""
import argparse
import importlib.util
import json
from pathlib import Path
from urllib.parse import urlsplit
from playwright.sync_api import sync_playwright

module=importlib.util.spec_from_file_location('inspection_browser',Path(__file__).with_name('workbench-inspection-routing.browser.py'))
helper=importlib.util.module_from_spec(module);module.loader.exec_module(helper)


def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--url',default='http://localhost:5173');parser.add_argument('--out',type=Path,required=True)
    args=parser.parse_args();assert urlsplit(args.url).hostname in ('localhost','127.0.0.1','::1')
    args.out.mkdir(parents=True,exist_ok=True);report=[]
    with sync_playwright() as pw:
        browser=pw.chromium.launch();page=browser.new_page(viewport={'width':1600,'height':1100})
        page.add_init_script(helper.OBSERVE)
        try:
            helper.open_workbench(page,args.url);page.get_by_role('button',name='新对话',exact=True).click()
            initial_ids=refined_ids=set()
            questions=[
                ('NEW','查询客户名称包含北京或上海，且状态不是已作废的订单，按下单日期从新到旧显示前5条。'),
                ('REFINE','其中客户名称包含上海的。'),
                ('REPLACE','把客户名称条件改为包含北京，保留状态不是已作废的条件，仍按下单日期从新到旧显示前5条。'),
            ]
            for index,(mode,query) in enumerate(questions):
                result,conversation,metrics=helper.ask(page,query,'ORDER',{'OVERVIEW_ORDER'})
                (args.out/f'{index}-result.json').write_text(json.dumps(result,ensure_ascii=False,indent=2),'utf-8')
                o=result['facts']['order']['overview'];assert o['appliedQuery']['mode']==mode,o['appliedQuery']
                rows=o['rows'];ids={row['record_id'] for row in rows}
                assert all(row['status']!='REJECTED' for row in rows)
                if index==0:initial_ids=ids
                if index==1:
                    assert ids<=initial_ids and all('上海' in row['customer_name'] for row in rows)
                    refined_ids=ids
                if index==2:
                    assert all('北京' in row['customer_name'] for row in rows)
                    assert ids and not ids&refined_ids,'Replacement must requery Beijing, not remain trapped in the Shanghai subset'
                report.append({'mode':mode,'runRef':result['runRef'],'conversation':conversation,'total':o['totalRecords'],
                               'returned':len(rows),'conditions':o['querySummary'],'metrics':metrics})
                page.screenshot(path=str(args.out/f'{index}.png'),full_page=True)
                print(json.dumps(report[-1],ensure_ascii=True),flush=True)
        finally:
            (args.out/'summary.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),'utf-8')
            (args.out/'last-events.json').write_text(json.dumps(page.evaluate('window.capture || {}'),ensure_ascii=False,indent=2),'utf-8')
            page.screenshot(path=str(args.out/'last-page.png'),full_page=True);browser.close()


if __name__=='__main__':main()
