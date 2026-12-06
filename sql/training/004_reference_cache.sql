CREATE TABLE IF NOT EXISTS mes_reference_revision (
  ref_key VARCHAR(40) NOT NULL PRIMARY KEY,
  revision BIGINT NOT NULL
);
INSERT IGNORE INTO mes_reference_revision(ref_key,revision) VALUES('production-reference',0);
CREATE TABLE IF NOT EXISTS mes_reference_cache_key (
  cache_key VARCHAR(200) NOT NULL PRIMARY KEY,
  revision BIGINT NOT NULL,
  expires_at TIMESTAMP NOT NULL,
  KEY idx_reference_key_revision(revision)
);
CREATE TABLE IF NOT EXISTS mes_cache_invalidation (
  cache_key VARCHAR(200) NOT NULL PRIMARY KEY,
  attempt_count INT NOT NULL DEFAULT 0,
  next_attempt_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
