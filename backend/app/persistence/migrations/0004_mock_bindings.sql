-- Pre-upgrade handoffs have no trustworthy binding. Never backfill one.
CREATE TABLE auth_domain (
    singleton_id INTEGER PRIMARY KEY CHECK (singleton_id = 1),
    mode TEXT NOT NULL
);
INSERT INTO auth_domain VALUES (1, 'mock');

CREATE TABLE mock_handoff_bindings (
    attempt_id TEXT PRIMARY KEY NOT NULL REFERENCES auth_handoffs(attempt_id) ON DELETE CASCADE,
    mock_subject TEXT NOT NULL CHECK (mock_subject IN ('fixture-user-001', 'fixture-user-002'))
);
CREATE INDEX idx_mock_binding_subject ON mock_handoff_bindings(mock_subject);

CREATE TABLE auth_barrier_metrics (
    singleton_id INTEGER PRIMARY KEY CHECK (singleton_id = 1),
    anonymous_invalidations INTEGER NOT NULL DEFAULT 0,
    bound_invalidations INTEGER NOT NULL DEFAULT 0
);
INSERT INTO auth_barrier_metrics(singleton_id) VALUES (1);
