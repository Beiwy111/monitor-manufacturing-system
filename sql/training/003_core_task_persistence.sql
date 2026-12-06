-- Explicit opt-in migration. Run only against the selected training database.
-- No original tables or task records are modified. Import the existing runtime
-- using tools/training/core-runtime-migration.py before enabling persistence.
CREATE TABLE IF NOT EXISTS mes_core_runtime_state (
    state_key VARCHAR(40) NOT NULL PRIMARY KEY,
    state_version BIGINT NOT NULL,
    state_json LONGTEXT NOT NULL,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
