"""Explicit, additive migrations on the named training Compose database only."""
import argparse,json,subprocess
from pathlib import Path

def main():
    ap=argparse.ArgumentParser();ap.add_argument('--stage',type=Path,required=True);args=ap.parse_args();root=Path(__file__).resolve().parents[2];stage=args.stage.resolve()
    cfg=json.loads((stage/'stack-private.json').read_text(encoding='utf8'))
    if cfg['project']!='mes-training-20261130' or cfg['database']!='mes_training':raise ValueError('Isolated training stack required')
    compose=['docker','compose','--env-file',str(stage/'stack.env'),'-f',str(root/'backend/deploy/training/compose.yaml')]
    command=compose+['exec','-T','mysql-primary','sh','-c','MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot']
    sql='USE mes_training;\n'+(root/'sql/training/001_event_outbox.sql').read_text(encoding='utf8')
    cache=root/'sql/training/004_reference_cache.sql'
    if cache.exists():sql+='\n'+cache.read_text(encoding='utf8')
    sql+='\nUSE mes_notifications;\n'+(root/'sql/training/002_notification_dedup.sql').read_text(encoding='utf8')
    completed=subprocess.run(command,input=sql.encode(),stdout=subprocess.PIPE,stderr=subprocess.PIPE)
    if completed.returncode:
        (stage/'checks/migration-errors.log').write_bytes(completed.stderr)
        raise RuntimeError('Training migration failed; inspect checks/migration-errors.log')
    probe_command=command[:-1]+[command[-1]+' -N -B']
    probe=subprocess.run(probe_command,input=b"SELECT COUNT(*) FROM information_schema.columns WHERE table_schema='mes_notifications' AND table_name='notification_inbox' AND column_name='notification_metadata';",stdout=subprocess.PIPE,stderr=subprocess.PIPE,timeout=30)
    if probe.returncode:raise RuntimeError('Training notification metadata schema check failed')
    if probe.stdout.strip()==b'0':
        extra='USE mes_notifications;\n'+(root/'sql/training/005_notification_metadata.sql').read_text(encoding='utf8')
        changed=subprocess.run(command,input=extra.encode(),stdout=subprocess.PIPE,stderr=subprocess.PIPE,timeout=30)
        if changed.returncode:raise RuntimeError('Training notification metadata migration failed')
    recovery='USE mes_notifications;\n'+(root/'sql/training/006_notification_metadata_recovery.sql').read_text(encoding='utf8')
    restored=subprocess.run(command,input=recovery.encode(),stdout=subprocess.PIPE,stderr=subprocess.PIPE,timeout=30)
    if restored.returncode:raise RuntimeError('Training notification source metadata recovery failed')
    print(json.dumps({'database':'mes_training','notificationDatabase':'mes_notifications','additiveMigrationsApplied':True,'originalDatabaseAccessed':False}))

if __name__=='__main__':main()
