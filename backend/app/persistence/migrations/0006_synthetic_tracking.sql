-- The first mutation creates revision 1. Removing the last game keeps the revision.
CREATE TABLE tracking_versions (
    user_id TEXT PRIMARY KEY NOT NULL REFERENCES users(user_id) ON DELETE CASCADE,
    revision INTEGER NOT NULL CHECK (revision > 0 AND typeof(revision) = 'integer')
);

-- Membership outlives Library replacement and support changes.
CREATE TABLE tracked_games (
    user_id TEXT NOT NULL REFERENCES tracking_versions(user_id) ON DELETE CASCADE,
    app_id INTEGER NOT NULL CHECK (app_id > 0),
    state TEXT NOT NULL CHECK (state IN ('active', 'paused', 'archived')),
    position INTEGER NOT NULL CHECK (position >= 0),
    added_at_ms INTEGER NOT NULL,
    PRIMARY KEY (user_id, app_id),
    UNIQUE (user_id, position)
) STRICT;
