"""Real local chat/Dify regression: six specialists, compound predicates and scoped follow-ups."""
import argparse
import importlib.util
import json
from decimal import Decimal
from pathlib import Path
from urllib.parse import urlsplit
from playwright.sync_api import sync_playwright

module = importlib.util.spec_from_file_location('inspection_browser', Path(__file__).with_name('workbench-inspection-routing.browser.py'))
helper = importlib.util.module_from_spec(module)
module.loader.exec_module(helper)

CASES = [
    ('ORDER', 'ORDER', '查询客户名称包含北京或上海、且审核状态不是已作废的订单，按下单日期从新到旧显示前5条。',
     '其中要求交货日期早于2026年11月1日的保留下来。', {'customer_name', 'status'}, 'required_delivery_date'),
    ('INVENTORY', 'SUPPLY', '查可用数量大于0且预留数量大于等于0的库存，按可用数量从多到少显示前5条。',
     '其中可用数量小于1000的。', {'quantity_available', 'quantity_reserved'}, 'quantity_available'),
    ('PRODUCTION', 'PRODUCTION', '查计划数量大于0且已完成数量小于1000的生产工单，按计划数量从多到少显示前5条。',
     '其中状态不是已取消的。', {'planned_quantity', 'completed_quantity'}, 'status'),
    ('QUALITY', 'QUALITY', '查抽样数量大于0且不合格数量大于0的检验记录，按检验时间从新到旧显示前5条。',
     '其中抽样数量不超过100的。', {'sample_quantity', 'unqualified_quantity'}, 'sample_quantity'),
    ('EQUIPMENT', 'EQUIPMENT', '查询设备名称包含机或台、且状态不是已报废的设备，按设备编码升序显示前5条。',
     '其中工位不为空的。', {'equipment_name', 'status'}, 'workstation'),
    ('AFTERSALES', 'AFTERSALES', '查询问题类型包含质量或故障、且状态不是已取消的售后单，按创建时间从新到旧显示前5条。',
     '其中等级为一般或重要的。', {'problem_type', 'status'}, 'case_level'),
]


def fields(node):
    if not isinstance(node, dict): return set()
    if 'field' in node: return {node['field']}
    if 'not' in node: return fields(node['not'])
    return set().union(*(fields(child) for child in node.get('and', node.get('or', []))))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--url', default='http://localhost:5173')
    parser.add_argument('--out', type=Path, required=True)
    parser.add_argument('--domains', nargs='*')
    args = parser.parse_args()
    assert urlsplit(args.url).hostname in ('localhost', '127.0.0.1', '::1')
    args.out.mkdir(parents=True, exist_ok=True)
    reports = []
    with sync_playwright() as pw:
        browser = pw.chromium.launch()
        page = browser.new_page(viewport={'width': 1600, 'height': 1100})
        errors = []
        page.on('pageerror', lambda error: errors.append(str(error)))
        page.add_init_script(helper.OBSERVE)
        try:
            helper.open_workbench(page, args.url)
            for domain, role, initial, followup, expected, extra in CASES:
                if args.domains and domain not in args.domains: continue
                page.get_by_role('button', name='新对话', exact=True).click()
                prior_ids = None
                previous_conversation = None
                for turn, query in enumerate([initial, followup]):
                    result, conversation, metrics = helper.ask(page, query, role, {'OVERVIEW_' + domain})
                    (args.out/f'{domain}-{turn}-result.json').write_text(json.dumps(result, ensure_ascii=False, indent=2), 'utf-8')
                    o = result['facts'][domain.lower()]['overview']
                    spec = o['appliedQuery']
                    assert spec['version'] == 1 and spec['mode'] == ('NEW' if turn == 0 else 'REFINE'), spec
                    plan = next(p for p in spec['queries'] if p['domain'] == domain)
                    assert expected <= fields(plan['where']), plan
                    if turn: assert extra in fields(plan['where']) and previous_conversation == conversation
                    ids = {str(row['record_id']) for row in o['rows']}
                    assert len(ids) == len(o['rows']) == o['returnedRecords']
                    assert o['sourceComplete'] and o['totalRecords'] >= len(ids)
                    if not turn: assert len(ids) <= 5 and plan['limit'] == 5
                    if prior_ids is not None: assert ids <= prior_ids
                    for row in o['rows']:
                        if domain == 'INVENTORY':
                            assert Decimal(row['quantity_available']) > 0 and Decimal(row['quantity_reserved']) >= 0
                            if turn: assert Decimal(row['quantity_available']) < 1000
                        if domain == 'PRODUCTION': assert Decimal(row['planned_quantity']) > 0 and Decimal(row['completed_quantity']) < 1000
                        if domain == 'QUALITY':
                            assert Decimal(row['sample_quantity']) > 0 and Decimal(row['unqualified_quantity']) > 0
                            if turn: assert Decimal(row['sample_quantity']) <= 100
                    assert not errors, errors
                    prior_ids, previous_conversation = ids, conversation
                    report = {'domain': domain, 'turn': turn, 'query': query, 'runRef': result['runRef'], 'conversation': conversation,
                              'total': o['totalRecords'], 'returned': len(ids), 'mode': spec['mode'], 'conditions': o['querySummary'], 'metrics': metrics}
                    reports.append(report)
                    (args.out/'summary.json').write_text(json.dumps(reports, ensure_ascii=False, indent=2), 'utf-8')
                    page.screenshot(path=str(args.out/f'{domain}-{turn}.png'), full_page=True)
                    print(json.dumps(report, ensure_ascii=True), flush=True)
        finally:
            (args.out/'summary.json').write_text(json.dumps(reports, ensure_ascii=False, indent=2), 'utf-8')
            (args.out/'last-events.json').write_text(json.dumps(page.evaluate('window.capture || {}'), ensure_ascii=False, indent=2), 'utf-8')
            (args.out/'last-page.txt').write_text(page.locator('body').inner_text(), 'utf-8')
            page.screenshot(path=str(args.out/'last-page.png'), full_page=True)
            browser.close()


if __name__ == '__main__': main()
