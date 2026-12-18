CREATE TABLE users (
    user_id TEXT PRIMARY KEY,
    identity_source TEXT NOT NULL CHECK (identity_source IN ('mock', 'steam')),
    mock_subject TEXT UNIQUE,
    steamid64 TEXT UNIQUE,
    status TEXT NOT NULL CHECK (status IN ('active', 'deleting')),
    created_at_ms INTEGER NOT NULL,
    last_login_at_ms INTEGER,
    deletion_requested_at_ms INTEGER,
    CHECK (
        (identity_source = 'mock' AND mock_subject IS NOT NULL AND steamid64 IS NULL)
        OR
        (identity_source = 'steam' AND mock_subject IS NULL AND steamid64 IS NOT NULL)
    ),
    CHECK (
        (status = 'active' AND deletion_requested_at_ms IS NULL)
        OR
        (status = 'deleting' AND deletion_requested_at_ms IS NOT NULL)
    )
);

CREATE TABLE app_sessions (
    token_hash BLOB PRIMARY KEY,
    user_id TEXT NOT NULL REFERENCES users(user_id) ON DELETE CASCADE,
    created_at_ms INTEGER NOT NULL,
    expires_at_ms INTEGER NOT NULL CHECK (expires_at_ms > created_at_ms),
    revoked_at_ms INTEGER
);

CREATE INDEX idx_app_sessions_user_revoked
    ON app_sessions(user_id, revoked_at_ms);

CREATE TABLE login_attempts (
    attempt_id TEXT PRIMARY KEY,
    state_hash BLOB NOT NULL UNIQUE,
    code_challenge TEXT NOT NULL,
    redirect_uri TEXT NOT NULL,
    created_at_ms INTEGER NOT NULL,
    expires_at_ms INTEGER NOT NULL
        CHECK (expires_at_ms = created_at_ms + 600000),
    completed_at_ms INTEGER
);

CREATE INDEX idx_login_attempts_expiry
    ON login_attempts(expires_at_ms);

CREATE TABLE auth_handoffs (
    attempt_id TEXT PRIMARY KEY
        REFERENCES login_attempts(attempt_id) ON DELETE CASCADE,
    created_at_ms INTEGER NOT NULL,
    expires_at_ms INTEGER NOT NULL
        CHECK (expires_at_ms = created_at_ms + 120000),
    consumed_at_ms INTEGER
);

CREATE INDEX idx_auth_handoffs_expiry
    ON auth_handoffs(expires_at_ms, consumed_at_ms);
