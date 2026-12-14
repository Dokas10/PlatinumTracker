CREATE TABLE games (
    app_id INTEGER PRIMARY KEY,
    name TEXT NOT NULL,
    metadata_updated_at TEXT
);

CREATE TABLE achievement_definitions (
    app_id INTEGER NOT NULL REFERENCES games(app_id) ON DELETE CASCADE,
    api_name TEXT NOT NULL,
    name TEXT,
    description TEXT,
    schema_updated_at TEXT,
    PRIMARY KEY (app_id, api_name)
);
