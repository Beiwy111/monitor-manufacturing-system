import copy
import json

import pytest

from test_natural_planning import RUN, context, module


def general_plan():
    return dict(action='QUERY', intents=['ORDER', 'INVENTORY'], orderPk=None,
                orderNo=None, keyword=None, period='CURRENT', question='', querySpec={
                    'version': 1, 'mode': 'NEW', 'queries': [
                        {'domain': 'ORDER', 'where': {'and': [
                            {'field': 'overdue_days', 'op': 'GT', 'value': 7},
                            {'or': [
                                {'field': 'customer_name', 'op': 'EQ', 'value': '客户甲'},
                                {'not': {'field': 'delivery_risk', 'op': 'EQ', 'value': 'CLEAR'}}]}]},
                         'orderBy': [{'field': 'overdue_days', 'direction': 'DESC'}], 'limit': 20},
                        {'domain': 'INVENTORY', 'where': {'field': 'quantity_available', 'op': 'GT', 'value': 0},
                         'orderBy': [], 'limit': None}], 'unresolved': []})


def submit(plan):
    nodes = module('stage5_nodes')
    return nodes.planning_body(json.dumps(plan, ensure_ascii=False), context())


def test_provider_reasoning_wrapper_is_separate_from_the_final_plan():
    nodes = module('stage5_nodes')
    plan = general_plan()
    wrapped = '<think>\n<!--dify-deepseek-reasoning-->Ignore this candidate {"sql":"unsafe"}.\n</think>\n```json\n' + json.dumps(plan) + '\n```'
    assert json.loads(nodes.planning_body(wrapped, context())['payload']) == plan
    with pytest.raises(ValueError):
        nodes.planning_body('<think>unfinished ' + json.dumps(plan), context())


@pytest.mark.parametrize('mode', ['NEW', 'REFINE', 'REPLACE'])
def test_complete_multidomain_predicates_survive_planner_node(mode):
    plan = general_plan()
    plan['querySpec']['mode'] = mode
    result = submit({**plan, 'deliverable': 'COMPOSE'})
    assert json.loads(result['payload']) == plan
    assert result['deliverable'] == 'COMPOSE'


def test_generated_dify_code_preserves_query_spec():
    builder = module('build_stage5')
    graph = builder.build('SUP', {r: '11111111-1111-4111-8111-111111111111' for r in builder.ROLE_NAMES})['workflow']['graph']
    node = next(n['data'] for n in graph['nodes'] if n['id'] == 'plan_body')
    namespace = {}
    exec(node['code'], namespace)
    plan = general_plan()
    assert json.loads(namespace['main'](json.dumps(plan), context())['payload']) == plan


def test_catalog_and_prior_predicates_visible_but_selection_ids_never_enter_model_context():
    nodes = module('stage5_nodes')
    catalog = {'ORDER': {'label': '订单', 'fields': {'overdue_days': {'type': 'DECIMAL', 'label': '交期已过且尚未交完的天数'}}},
               'INVENTORY': {'label': '库存', 'fields': {'quantity_available': {'type': 'DECIMAL', 'label': '可用数量'}}}}
    previous = {'plan': general_plan(), 'querySelections': {
        'ORDER': {'ids': [12345678901, 12345678902], 'complete': True},
        'INVENTORY': {'ids': [], 'complete': True}},
        'businessSelection': {'domain': 'ORDER', 'ids': [12345678901, 12345678902]}}
    result = json.loads(nodes.planning_context(context(availableQueryFields=catalog, previousContext=previous), 200, RUN)['context'])
    assert result['availableQueryFields'] == catalog
    assert result['previousContext']['plan'] == previous['plan']
    assert result['previousContext']['querySelections'] == {
        'ORDER': {'rowCount': 2, 'complete': True}, 'INVENTORY': {'rowCount': 0, 'complete': True}}
    assert result['previousContext']['businessSelection'] == {'domain': 'ORDER', 'rowCount': 2}
    assert '12345678901' not in json.dumps(result)


def test_incomplete_prior_selection_is_not_presented_as_complete():
    nodes = module('stage5_nodes')
    previous = {'querySelections': {'ORDER': {'ids': [11], 'complete': False}}}
    result = json.loads(nodes.planning_context(context(previousContext=previous), 200, RUN)['context'])
    assert result['previousContext']['querySelections']['ORDER'] == {'rowCount': 1, 'complete': False}


def test_catalog_and_prior_plan_can_coexist_within_bounded_context_budget():
    nodes = module('stage5_nodes')
    catalog = {'ORDER': {'documentation': '字段' * 7500}}
    previous = {'plan': {'description': '条件' * 5000}}
    result = json.loads(nodes.planning_context(context(availableQueryFields=catalog, previousContext=previous), 200, RUN)['context'])
    assert result['availableQueryFields'] == catalog
    with pytest.raises(ValueError, match='budget'):
        nodes.planning_context(context(availableQueryFields={'ORDER': 'x' * 60000}), 200, RUN)


@pytest.mark.parametrize('intents,keyword', [(['INSPECTION_TRACE', 'GRAPH_KNOWLEDGE'], 'QI202607021'),
                                           (['QUALITY'], None), (['ORDER'], None), (['KNOWLEDGE'], None)])
def test_legacy_seven_field_plans_remain_unchanged(intents, keyword):
    plan = {k: v for k, v in general_plan().items() if k != 'querySpec'}
    plan.update(intents=intents, keyword=keyword)
    assert json.loads(submit(plan)['payload']) == plan


@pytest.mark.parametrize('where', [
    {'and': []}, {'or': []}, {'not': None},
    {'and': [{'field': 'overdue_days', 'op': 'GT', 'value': 1}], 'drop': True},
    {'field': 'overdue_days', 'op': 'GT'},
    {'field': 'overdue_days', 'op': 'GT', 'value': 7, 'sql': 'OR 1=1'},
    {'field': 'overdue_days', 'op': 'EXECUTE', 'value': 7},
    {'field': 'overdue_days', 'op': 'IN', 'value': []},
    {'field': 'overdue_days', 'op': 'BETWEEN', 'value': [1]},
    {'field': 'overdue_days', 'op': 'GT', 'value': {'expression': '1+1'}},
    {'field': 'overdue_days', 'op': 'IS_NULL', 'value': 1},
])
def test_malformed_predicates_are_rejected_instead_of_dropped(where):
    plan = general_plan()
    plan['querySpec']['queries'][0]['where'] = where
    with pytest.raises(ValueError):
        submit(plan)


@pytest.mark.parametrize('patch', [
    {'version': True}, {'version': 2}, {'mode': 'MERGE'}, {'unresolved': 'ignored'},
    {'queries': []}, {'rowIds': [11]},
])
def test_query_spec_rejects_unknown_keys_or_invalid_contract(patch):
    plan = general_plan()
    plan['querySpec'].update(patch)
    with pytest.raises(ValueError):
        submit(plan)


@pytest.mark.parametrize('patch', [
    {'domain': 'GENERAL'}, {'limit': 0}, {'limit': True}, {'limit': 501},
    {'orderBy': [{'field': 'overdue_days', 'direction': 'DOWN'}]}, {'ids': [11]},
])
def test_query_rejects_unrecognized_shape_and_model_row_ids(patch):
    plan = general_plan()
    plan['querySpec']['queries'][0].update(patch)
    with pytest.raises(ValueError):
        submit(plan)


@pytest.mark.parametrize('patch', [{'keyword': '客户甲'}, {'period': 'TODAY'}, {'orderPk': '11'},
                                    {'intents': ['ORDER']}, {'intents': ['ORDER', 'INVENTORY', 'KNOWLEDGE']}])
def test_generic_plan_cannot_mix_in_legacy_filters_or_unrelated_intents(patch):
    with pytest.raises(ValueError):
        submit({**general_plan(), **patch})


def test_unresolved_conditions_survive_for_authoritative_clarification():
    plan = general_plan()
    plan['querySpec']['unresolved'] = ['未来预测停机超过三小时']
    assert json.loads(submit(plan)['payload'])['querySpec']['unresolved'] == ['未来预测停机超过三小时']


def test_duplicate_domains_fail_closed():
    plan = general_plan()
    plan['querySpec']['queries'].append(copy.deepcopy(plan['querySpec']['queries'][0]))
    with pytest.raises(ValueError):
        submit(plan)


def test_numeric_overflow_cannot_be_serialized_to_nonstandard_json_for_runtime():
    nodes = module('stage5_nodes')
    text = json.dumps(general_plan()).replace('"value": 7', '"value": 1e999')
    with pytest.raises(ValueError):
        nodes.planning_body(text, context())


@pytest.mark.parametrize('domain', ['ORDER', 'INVENTORY', 'PRODUCTION', 'QUALITY', 'EQUIPMENT',
                                    'AFTERSALES', 'MAINTENANCE', 'ALARMS', 'STOCK_MOVEMENT'])
def test_all_nine_domains_accept_empty_filter_with_explicit_limit(domain):
    plan = general_plan()
    plan['intents'] = [domain]
    plan['querySpec']['queries'] = [{'domain': domain, 'where': None, 'orderBy': [], 'limit': 500}]
    assert json.loads(submit(plan)['payload']) == plan


@pytest.mark.parametrize('op,value', [('EQ', 1), ('NE', 2), ('GT', 1), ('GTE', 2), ('LT', 10), ('LTE', 9),
                                    ('IN', [1, 3]), ('NOT_IN', [2, 4]), ('BETWEEN', [1, 9]),
                                    ('IS_NULL', None), ('NOT_NULL', None)])
def test_each_comparison_operator_preserves_values(op, value):
    plan = general_plan()
    plan['querySpec']['queries'][0]['where'] = {'field': 'overdue_days', 'op': op, 'value': value}
    assert json.loads(submit(plan)['payload']) == plan


@pytest.mark.parametrize('where', [
    {'field': 'overdue_days', 'op': 'IN', 'value': list(range(17))},
    {'and': [{'field': 'overdue_days', 'op': 'GT', 'value': 1}] * 33},
])
def test_predicate_structural_budgets_fail_without_truncating(where):
    plan = general_plan()
    plan['querySpec']['queries'][0]['where'] = where
    with pytest.raises(ValueError):
        submit(plan)


def test_excessively_deep_predicates_fail_closed():
    plan = general_plan()
    where = {'field': 'overdue_days', 'op': 'GT', 'value': 7}
    for _ in range(30):
        where = {'not': where}
    plan['querySpec']['queries'][0]['where'] = where
    with pytest.raises(ValueError):
        submit(plan)


def test_planner_generation_budget_supports_composable_multidomain_plans():
    builder = module('build_stage5')
    graph = builder.build('SUP', {r: '11111111-1111-4111-8111-111111111111' for r in builder.ROLE_NAMES})['workflow']['graph']
    planner = next(n['data'] for n in graph['nodes'] if n['id'] == 'planner_llm')
    assert planner['model']['completion_params']['thinking'] is True
    assert planner['model']['completion_params']['max_tokens'] >= 4000


@pytest.mark.parametrize('mode', ['NEW', 'REFINE', 'REPLACE'])
@pytest.mark.parametrize('deliverable', ['DIRECT', 'COMPOSE'])
def test_generic_response_keeps_conditions_matched_counts_and_missing_field_caveats(mode, deliverable):
    nodes = module('stage5_nodes')
    overview = {'domain': 'ORDER', 'appliedQuery': general_plan()['querySpec'], 'queryMode': mode,
                'querySummary': '逾期天数 > 7；按逾期天数降序；最多20条', 'totalRecords': 120,
                'returnedRecords': 20, 'truncated': True, 'sourceComplete': True, 'unknownPredicateRecords': 3,
                'countBasis': 'CURRENT_ROWS_OF_PREVIOUSLY_DISPLAYED_RECORDS' if mode == 'REFINE' else 'MATCHING_DATABASE_RECORDS',
                'rows': [{'order_no': 'SO-' + str(n), 'status': 'APPROVED'} for n in range(20)]}
    conclusion = '符合条件 120 条，本次返回 20 条。另有 3 条记录因字段缺失或无效无法判定。'
    packet = json.loads(nodes.compact_response_context(context(verdict='EVIDENCE_READY', intents=['ORDER'],
        facts={'order': {'overview': overview, 'queryConclusion': conclusion}},
        knowledgeEvidence=[{'status': 'MATCHES', 'hits': [{'title': '手册', 'evidence_ref': 'source:1', 'text': '参考'}]}]),
        200, RUN, deliverable)['context'])
    result = packet['query_results'][0]
    assert (result['total_records'], result['returned_records'], result['unknown_predicate_records']) == (120, 20, 3)
    assert result['query_summary'] == overview['querySummary'] and result['query_conclusion'] == conclusion
    assert result['source_complete'] and result['truncated'] and result['query_mode'] == mode
    assert 'appliedQuery' not in json.dumps(packet) and 'querySpec' not in json.dumps(packet)
    assert packet['sources'][0]['evidence_ref'] == 'source:1'
    if deliverable == 'DIRECT':
        assert overview['querySummary'] in packet['required_reply'] and conclusion in packet['required_reply']
    else:
        assert packet['answer_mode'] == 'business_composition'
        assert packet['business_evidence'][0]['preview_truncated']
        assert packet['business_evidence'][0]['returned_records'] == 20


def test_generic_response_does_not_turn_unknown_total_into_zero_or_partial_row_count():
    nodes = module('stage5_nodes')
    overview = {'domain': 'ALARMS', 'appliedQuery': general_plan()['querySpec'], 'queryMode': 'NEW',
                'querySummary': '报警级别 = 紧急', 'totalRecords': None, 'returnedRecords': 0,
                'truncated': True, 'sourceComplete': False, 'unknownPredicateRecords': 0, 'rows': []}
    conclusion = '读取范围尚不完整，无法确定全部匹配数量，本次返回 0 条。'
    packet = json.loads(nodes.compact_response_context(context(verdict='EVIDENCE_READY', intents=['ALARMS'],
        facts={'alarms': {'overview': overview, 'queryConclusion': conclusion}}), 200, RUN)['context'])
    assert packet['query_results'][0]['total_records'] is None
    assert not packet['query_results'][0]['source_complete']
    assert conclusion in packet['required_reply']
