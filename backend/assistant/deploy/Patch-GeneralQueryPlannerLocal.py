"""Patch only the local SUP query planner and response nodes; preserve existing graphs and settings."""
import argparse
import copy
import hashlib
import json
import subprocess
import sys
from pathlib import Path

TARGETS = {'planner_input', 'plan_body', 'response_context', 'planner_llm'}


def digest(graph):
    return hashlib.sha256(json.dumps(graph, sort_keys=True).encode()).hexdigest()


def state_digest(workflow):
    # Compare configuration without exporting credential values from the container.
    return digest({'graph': workflow.graph_dict, 'features': workflow.features_dict,
                   'environment': [v.model_dump(mode='json') for v in workflow.environment_variables],
                   'conversation': [v.model_dump(mode='json') for v in workflow.conversation_variables]})


def patched(graph, source, prompt):
    result = copy.deepcopy(graph)
    found = set()
    for node in result['nodes']:
        if node['id'] not in TARGETS:
            continue
        found.add(node['id'])
        data = node['data']
        if node['id'] == 'planner_llm':
            systems = [p for p in data['prompt_template'] if p['role'] == 'system']
            if len(systems) != 1:
                raise ValueError('Unexpected SUP system prompt structure')
            systems[0]['text'] = prompt
            data['model']['completion_params']['max_tokens'] = 4000
            data['model']['completion_params']['thinking'] = True
        else:
            offset = data['code'].rfind('\ndef main(')
            if offset < 0:
                raise ValueError('Missing existing node entrypoint')
            data['code'] = source + '\n' + data['code'][offset:]
    if found != TARGETS:
        raise ValueError('Unexpected SUP graph nodes')
    return result


def container_main():
    sys.path.insert(0, '/app/api')
    from gevent import monkey
    monkey.patch_all()
    from app_factory import create_app
    from extensions.ext_database import db
    from sqlalchemy.orm import Session
    from models.model import App
    from models.account import Account
    from services.workflow_service import WorkflowService
    request = json.load(sys.stdin)
    _, app = create_app()
    with app.app_context(), app.test_request_context('/'):
        with Session(db.engine, expire_on_commit=False) as session:
            model = session.get(App, request['app_id'])
            if model is None or model.name != request['expected_name']:
                raise ValueError('Unexpected local SUP app')
            service = WorkflowService()
            published = service.get_published_workflow(app_model=model, session=session)
            draft = service.get_draft_workflow(app_model=model, session=session)
            if request['action'] == 'inspect':
                result = {'published_graph': published.graph_dict, 'draft_graph': draft.graph_dict,
                          'published_version': published.version, 'draft_hash': digest(draft.graph_dict),
                          'published_hash': digest(published.graph_dict),
                          'published_state': state_digest(published), 'draft_state': state_digest(draft)}
            else:
                if state_digest(published) != request['published_state'] or state_digest(draft) != request['draft_state']:
                    raise ValueError('Workflow changed after backup; inspect again')
                account = session.get(Account, model.created_by)
                account.set_tenant_id_with_session(model.tenant_id, session=session)
                if str(account.current_role) not in ('owner', 'admin'):
                    raise ValueError('Existing workspace administrator required')
                old_draft_graph = copy.deepcopy(draft.graph_dict)
                old_features = draft.features_dict
                old_env = draft.environment_variables
                old_conversation = draft.conversation_variables
                changed = patched(published.graph_dict, request['source'], request['prompt'])
                restored_graph = patched(old_draft_graph, request['source'], request['prompt'])
                published_ok = False
                try:
                    draft = service.sync_draft_workflow(app_model=model, graph=changed, features=published.features_dict,
                        unique_hash=draft.unique_hash, account=account, environment_variables=published.environment_variables,
                        conversation_variables=published.conversation_variables, session=session)
                    session.commit()
                    release = service.publish_workflow(session=session, app_model=model, account=account,
                        marked_name='General business queries v1', marked_comment='Typed conditions and scoped follow-ups; existing agent graph retained.')
                    session.flush()
                    model.workflow_id = release.id
                    model.updated_by = account.id
                    session.commit()
                    published_ok = True
                finally:
                    # Restore ALL draft settings even when only settings (not graph) differed.
                    session.rollback()
                    draft = service.get_draft_workflow(app_model=model, session=session)
                    service.sync_draft_workflow(app_model=model, graph=restored_graph if published_ok else old_draft_graph,
                        features=old_features, unique_hash=draft.unique_hash, account=account,
                        environment_variables=old_env, conversation_variables=old_conversation, session=session)
                    session.commit()
                result = {'published_version': release.version, 'app_id': model.id,
                          'changed_nodes': sorted(TARGETS), 'published_hash': digest(release.graph_dict),
                          'unpublished_edits_preserved': True}
    print('GENERAL_QUERY_RESULT:' + json.dumps(result, ensure_ascii=True))


def local_main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('action', choices=['inspect', 'deploy'])
    parser.add_argument('--backup', type=Path, required=True)
    args = parser.parse_args()
    root = Path(__file__).resolve().parents[3]
    base = root / 'backend/assistant/agents'
    mapped = json.loads((base/'bindings.stage5.local.json').read_text('utf-8'))['apps']['SUP']
    request = {'action': args.action, 'app_id': mapped['app_id'], 'expected_name': mapped['name']}
    if args.action == 'deploy':
        saved = json.loads(args.backup.read_text('utf-8'))
        request.update({k: saved[k] for k in ('published_hash', 'draft_hash', 'published_state', 'draft_state')})
        request['source'] = (base/'scripts/stage5_nodes.py').read_text('utf-8')
        request['prompt'] = (base/'prompts/stage5/PLANNER.txt').read_text('utf-8')
        patched(saved['published_graph'], request['source'], request['prompt'])
    subprocess.run(['docker', 'cp', str(Path(__file__).resolve()), 'mes-dify-local-api-1:/tmp/mes-general-query-patch.py'], check=True, capture_output=True)
    proc = subprocess.run(['docker', 'exec', '-i', 'mes-dify-local-api-1', 'python', '/tmp/mes-general-query-patch.py', '--container'],
                          input=json.dumps(request, ensure_ascii=True), text=True, encoding='utf-8', capture_output=True, timeout=180)
    lines = [line for line in proc.stdout.splitlines() if line.startswith('GENERAL_QUERY_RESULT:')]
    if not lines:
        # Diagnostics remain local and are not echoed into chat.
        diagnostic = args.backup.with_suffix('.error.log')
        diagnostic.parent.mkdir(parents=True, exist_ok=True)
        diagnostic.write_text(proc.stderr[-12000:], 'utf-8')
        raise RuntimeError('Local Dify patch failed; inspect private diagnostics')
    result = json.loads(lines[-1].split(':', 1)[1])
    if args.action == 'inspect':
        args.backup.parent.mkdir(parents=True, exist_ok=True)
        with args.backup.open('x', encoding='utf-8') as output:
            json.dump(result, output, ensure_ascii=False, indent=2)
        print(json.dumps({'published_version': result['published_version'], 'node_count': len(result['published_graph']['nodes']),
                          'draft_differs': result['draft_hash'] != result['published_hash'], 'backup': str(args.backup)}))
    else:
        args.backup.with_suffix('.deployment.json').write_text(json.dumps(result, indent=2), 'utf-8')
        print(json.dumps(result))


if __name__ == '__main__':
    if '--container' in sys.argv:
        container_main()
    else:
        local_main()
