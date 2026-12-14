CREATE TABLE IF NOT EXISTS upload_history (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    file_name TEXT NOT NULL,
    uploaded_at TEXT NOT NULL,
    total_count INTEGER NOT NULL,
    valid_count INTEGER NOT NULL,
    invalid_count INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS upload_record (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    upload_id INTEGER NOT NULL,
    row_number INTEGER NOT NULL,
    name TEXT NOT NULL,
    email TEXT NOT NULL,
    department TEXT NOT NULL,
    is_valid INTEGER NOT NULL,
    error_reasons_json TEXT NOT NULL,
    FOREIGN KEY (upload_id) REFERENCES upload_history(id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_upload_record_upload_row
    ON upload_record (upload_id, row_number);
