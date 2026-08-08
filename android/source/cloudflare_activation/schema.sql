CREATE TABLE IF NOT EXISTS activation_codes (
    code_hash TEXT PRIMARY KEY,
    serial INTEGER NOT NULL UNIQUE,
    device_hash TEXT,
    receipt TEXT,
    activated_at TEXT,
    last_seen_at TEXT,
    app_version TEXT,
    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    disabled INTEGER NOT NULL DEFAULT 0 CHECK (disabled IN (0, 1))
);

CREATE INDEX IF NOT EXISTS idx_activation_codes_device
ON activation_codes(device_hash);
