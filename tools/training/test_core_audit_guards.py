"""No network or database writes: prove audit tools reject unsafe targets."""
import importlib.util
from pathlib import Path
from types import SimpleNamespace
import unittest
from unittest.mock import Mock, patch

HERE=Path(__file__).parent


def load(filename,name):
    spec=importlib.util.spec_from_file_location(name,HERE/filename)
    module=importlib.util.module_from_spec(spec);spec.loader.exec_module(module);return module


class AuditGuardTests(unittest.TestCase):
    def setUp(self):
        self.performance=load('core-performance-baseline.py','guard_performance')
        self.config={'database':'mes_core_audit_000001','username':'mes_core_000001',
                     'mysqlPort':3306,'httpPort':28088,'redisPort':26379}
        self.process=Mock()
        self.process.cmdline.return_value=['java','CoreFlowAuditMain','--server.port=28088','--mes.runtime.persistence-enabled=true']
        self.process.environ.return_value={'SPRING_DATASOURCE_URL':'jdbc:mysql://127.0.0.1:3306/mes_core_audit_000001?x=1',
            'SPRING_DATASOURCE_USERNAME':'mes_core_000001','SPRING_DATA_REDIS_PORT':'26379'}
    def validate(self):
        connection=SimpleNamespace(status='LISTEN',laddr=SimpleNamespace(port=28088),pid=42)
        with patch.object(self.performance.psutil,'net_connections',return_value=[connection]),patch.object(self.performance.psutil,'Process',return_value=self.process):
            return self.performance.validate_http_target(self.config)
    def test_original_database_is_rejected_even_on_audit_port(self):
        self.process.environ.return_value['SPRING_DATASOURCE_URL']='jdbc:mysql://127.0.0.1:3306/display_manufacturing?x=1'
        with self.assertRaises(RuntimeError):self.validate()
    def test_wrong_process_is_rejected_before_any_http(self):
        self.process.cmdline.return_value=['java','RealApplication','--server.port=28088']
        with self.assertRaises(RuntimeError):self.validate()
    def test_original_redis_is_rejected(self):
        self.process.environ.return_value['SPRING_DATA_REDIS_PORT']='6379'
        with self.assertRaises(RuntimeError):self.validate()
    def test_expected_process_and_configuration_are_accepted(self):
        self.assertIs(self.validate(),self.process)
    def test_migration_refuses_original_database_before_connecting(self):
        migration=load('core-runtime-migration.py','guard_migration')
        self.config['database']='display_manufacturing'
        with patch.object(migration.pymysql,'connect') as connect:
            with self.assertRaises(ValueError):migration.connect_audit(self.config)
            connect.assert_not_called()


if __name__=='__main__':unittest.main()
