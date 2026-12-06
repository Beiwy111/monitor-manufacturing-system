"""Explicit, non-destructive import into the restricted audit database only."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import pymysql


def connect_audit(config):
    legacy=(bool(re.fullmatch(r'mes_core_audit_\d{6}',config.get('database',''))) and config.get('username','').startswith('mes_core_') and (config.get('mysqlPort'),config.get('httpPort'),config.get('redisPort'))==(3306,28088,26379))
    training=(config.get('database')=='mes_training' and config.get('username')=='mes_training_app' and (config.get('mysqlPort'),config.get('httpPort'),config.get('redisPort'))==(23306,28088,26380))
    if not (legacy or training):
        raise ValueError('Only the restricted audit database and isolated ports are accepted')
    db = pymysql.connect(host='127.0.0.1', port=config['mysqlPort'], user=config['username'], password=config['password'],
                         database=config['database'], charset='utf8mb4', autocommit=False)
    with db.cursor() as q:
        q.execute('SELECT DATABASE()'); assert q.fetchone()[0] == config['database']
        q.execute('SHOW GRANTS')
        if re.search(r'GRANT (?!USAGE)[^;]*ON \*\.\*', str(q.fetchall())):
            db.close(); raise ValueError('Global privileges are not allowed')
    return db


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--config', type=Path, required=True)
    parser.add_argument('--source-json', type=Path, required=True)
    parser.add_argument('--output', type=Path, required=True)
    parser.add_argument('--apply', action='store_true')
    args = parser.parse_args()
    config = json.loads(args.config.read_text(encoding='utf-8-sig'))
    raw = args.source_json.read_bytes()
    state = json.loads(raw.decode('utf-8-sig'))
    if not isinstance(state, dict): raise ValueError('Runtime must be an object')
    for key in ('inboundTasks', 'issueTasks', 'operatorNotices'):
        if key in state and not isinstance(state[key], list): raise ValueError('Invalid task list: ' + key)
    if 'extras' in state and not isinstance(state['extras'], dict): raise ValueError('Invalid extras')
    document = json.dumps(state, ensure_ascii=False, separators=(',', ':'))
    report = {'database': config['database'], 'apply': args.apply, 'sourceSha256': hashlib.sha256(raw).hexdigest(),
              'taskCounts': {k: len(state.get(k, [])) for k in ('inboundTasks', 'issueTasks')},
              'sourceCompletedInbound': sum(t.get('status') == '已入库' for t in state.get('inboundTasks', []))}
    db = connect_audit(config)
    try:
        if args.apply:
            script = Path(__file__).resolve().parents[2] / 'sql/training/003_core_task_persistence.sql'
            sql = '\n'.join(line for line in script.read_text(encoding='utf-8').splitlines() if not line.lstrip().startswith('--'))
            with db.cursor() as q:
                for statement in sql.split(';'):
                    if statement.strip(): q.execute(statement)
                # No UPDATE/DELETE: re-running never overwrites an existing task aggregate.
                q.execute("INSERT IGNORE INTO mes_core_runtime_state(state_key,state_version,state_json) VALUES('core',0,%s)", (document,))
                report['imported'] = q.rowcount == 1
                q.execute("SELECT state_version,state_json FROM mes_core_runtime_state WHERE state_key='core'")
                version, saved = q.fetchone()
                report['storedVersion'] = version
                if report['imported']: assert json.loads(saved) == state
            db.commit()
        else:
            db.rollback(); report['imported'] = False
    finally:
        db.close()
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding='utf-8')
    print(json.dumps(report, ensure_ascii=False))


if __name__ == '__main__':
    main()
