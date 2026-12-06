-- Notification service storage: separate schema and owner from core MES.
CREATE TABLE IF NOT EXISTS notification_event (
  event_id VARCHAR(36) NOT NULL PRIMARY KEY,
  payload_sha256 VARCHAR(64) NOT NULL,
  received_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE TABLE IF NOT EXISTS notification_inbox (
  notification_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  event_id VARCHAR(36) NOT NULL,
  receiver_role VARCHAR(30) NOT NULL,
  receiver_username VARCHAR(80) NOT NULL DEFAULT '',
  event_type VARCHAR(80) NOT NULL,
  aggregate_id VARCHAR(100) NOT NULL,
  title VARCHAR(200) NOT NULL,
  content VARCHAR(1000) NOT NULL,
  target_path VARCHAR(255) NOT NULL,
  kind VARCHAR(30) NOT NULL,
  occurred_at TIMESTAMP NOT NULL,
  read_status TINYINT NOT NULL DEFAULT 0,
  notification_metadata VARCHAR(4096) NULL,
  UNIQUE KEY uq_notification_recipient(event_id,receiver_role,receiver_username),
  KEY idx_notification_scope(receiver_role,receiver_username,occurred_at)
);
