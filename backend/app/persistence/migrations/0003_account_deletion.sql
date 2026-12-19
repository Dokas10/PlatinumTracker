-- One mock subject only. Pre-migration attempts share the initial generation.
CREATE TABLE auth_generation (
    singleton_id INTEGER PRIMARY KEY CHECK (singleton_id = 1),
    generation INTEGER NOT NULL CHECK (generation >= 0)
);
INSERT INTO auth_generation (singleton_id, generation) VALUES (1, 0);
ALTER TABLE login_attempts ADD COLUMN generation INTEGER NOT NULL DEFAULT 0
    CHECK (generation >= 0);

CREATE TABLE pending_account_deletions (
    operation_id TEXT PRIMARY KEY NOT NULL,
    user_id TEXT NOT NULL UNIQUE REFERENCES users(user_id) ON DELETE CASCADE,
    state TEXT NOT NULL CHECK (state IN ('leased', 'retry_wait')),
    created_at_ms INTEGER NOT NULL,
    updated_at_ms INTEGER NOT NULL,
    attempt_count INTEGER NOT NULL DEFAULT 0 CHECK (attempt_count >= 0),
    failure_count INTEGER NOT NULL DEFAULT 0 CHECK (failure_count >= 0),
    lease_expiration_count INTEGER NOT NULL DEFAULT 0 CHECK (lease_expiration_count >= 0),
    last_lease_expired_at_ms INTEGER,
    alert_pending INTEGER NOT NULL DEFAULT 0 CHECK (alert_pending IN (0, 1)),
    last_attempt_at_ms INTEGER,
    last_failure_at_ms INTEGER,
    last_failure_code TEXT,
    next_attempt_at_ms INTEGER,
    lease_owner TEXT,
    lease_expires_at_ms INTEGER,
    lease_generation INTEGER NOT NULL DEFAULT 0 CHECK (lease_generation >= 0),
    CHECK (
        (state = 'leased' AND lease_owner IS NOT NULL AND lease_expires_at_ms IS NOT NULL
            AND next_attempt_at_ms IS NULL)
        OR (state = 'retry_wait' AND lease_owner IS NULL AND lease_expires_at_ms IS NULL
            AND next_attempt_at_ms IS NOT NULL)
    )
);
CREATE INDEX idx_deletion_retry_due ON pending_account_deletions(next_attempt_at_ms)
    WHERE state = 'retry_wait';
CREATE INDEX idx_deletion_lease_expiry ON pending_account_deletions(lease_expires_at_ms)
    WHERE state = 'leased';

CREATE TABLE deletion_worker_health (
    singleton_id INTEGER PRIMARY KEY CHECK (singleton_id = 1),
    last_poll_at_ms INTEGER NOT NULL,
    last_successful_recovery_at_ms INTEGER,
    last_error_code TEXT
);
