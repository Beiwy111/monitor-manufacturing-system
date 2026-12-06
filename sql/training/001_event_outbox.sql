-- Apply explicitly to the isolated primary, with the migration account.
CREATE TABLE IF NOT EXISTS mes_event_outbox (
  event_id VARCHAR(36) NOT NULL PRIMARY KEY,
  event_type VARCHAR(80) NOT NULL,
  aggregate_id VARCHAR(100) NOT NULL,
  trace_id VARCHAR(32) NOT NULL,
  payload LONGTEXT NOT NULL,
  status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
  attempt_count INT NOT NULL DEFAULT 0,
  next_attempt_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  lease_until TIMESTAMP NULL,
  claimed_by VARCHAR(64) NULL,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  published_at TIMESTAMP NULL,
  KEY idx_mes_outbox_pending(status,next_attempt_at,created_at)
);
