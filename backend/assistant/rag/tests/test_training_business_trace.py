import uuid
import pytest
from mes_knowledge.graph.business import validate_export


def packet():
    nodes = [
        ('Order', 'customer_order', '1', {'status': 'APPROVED'}),
        ('Dispatch', 'dispatch_task', '2', {'status': 'COMPLETED', 'completed_quantity': 10}),
        ('Report', 'work_report', '3', {'status': 'SUBMITTED', 'completed_quantity': 10}),
        ('Inspection', 'quality_inspection', '4', {'status': 'PASSED', 'revision': 8}),
        ('Receipt', 'inventory_transaction', '5', {'status': 'PRODUCT_IN', 'quantity': 10}),
    ]
    return dict(schemaVersion='1', exportId=str(uuid.uuid4()), scope={'orderPk': '1'},
                sourceObservedAt='2026-11-30T00:00:00+00:00', readFinishedAt='2026-11-30T00:00:01+00:00',
                complete=True, missingLinks=[],
                nodes=[dict(id=kind+':'+pk, kind=kind, source_table=table, source_id=pk, properties=props)
                       for kind, table, pk, props in nodes],
                edges=[dict(id='INSPECTED_INBOUND:inventory_transaction:5', source='Inspection:4',
                            target='Receipt:5', type='INSPECTED_INBOUND', source_table='inventory_transaction',
                            source_id='5', reliability='CONFIRMED')])


def test_core_kinds_and_sealed_receipt_identity_are_accepted_by_existing_validator():
    assert validate_export(packet(), '1')['edges'][0]['source_id'] == '5'


def test_new_kinds_do_not_allow_private_properties_or_invented_receipt_provenance():
    data = packet()
    data['nodes'][1]['properties']['operator_name'] = 'private'
    with pytest.raises(ValueError):
        validate_export(data, '1')
    data = packet()
    data['edges'][0]['source_id'] = '999'
    with pytest.raises(ValueError):
        validate_export(data, '1')
