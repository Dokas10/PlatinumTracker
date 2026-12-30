-- Pre-upgrade accounts have no attempt. Record each login trigger with the
-- session so a failed seed needs no compensating write to remain observable.
ALTER TABLE users ADD COLUMN library_login_at_ms INTEGER;

CREATE TABLE library_snapshots (
    user_id TEXT PRIMARY KEY NOT NULL REFERENCES users(user_id) ON DELETE CASCADE,
    snapshot_id TEXT NOT NULL UNIQUE,
    data_source TEXT NOT NULL CHECK (data_source = 'synthetic'),
    checked_at_ms INTEGER NOT NULL,
    UNIQUE (user_id, snapshot_id)
);

CREATE TABLE library_entries (
    user_id TEXT NOT NULL,
    snapshot_id TEXT NOT NULL,
    app_id INTEGER NOT NULL CHECK (app_id > 0),
    name TEXT NOT NULL CHECK (length(name) > 0),
    support_status TEXT NOT NULL CHECK (support_status IN ('supported', 'unsupported')),
    page_token TEXT NOT NULL UNIQUE CHECK (length(page_token) = 43),
    PRIMARY KEY (user_id, app_id),
    FOREIGN KEY (user_id, snapshot_id)
        REFERENCES library_snapshots(user_id, snapshot_id) ON DELETE CASCADE
);
