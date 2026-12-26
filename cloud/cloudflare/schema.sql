CREATE TABLE IF NOT EXISTS bridge_state (
 id INTEGER PRIMARY KEY CHECK (id = 1),
 revision INTEGER NOT NULL DEFAULT 0,
 payload TEXT NOT NULL
);
INSERT OR IGNORE INTO bridge_state (id, revision, payload)
VALUES (1, 0, '{"lastSeen":0,"command":null}');

-- Conservative reservations: failures and overwritten bytes still count.
CREATE TABLE IF NOT EXISTS r2_budget (
 id INTEGER PRIMARY KEY CHECK (id = 1),
 month TEXT NOT NULL DEFAULT '',
 class_a INTEGER NOT NULL DEFAULT 0,
 class_b INTEGER NOT NULL DEFAULT 0,
 reserved_bytes INTEGER NOT NULL DEFAULT 0
);
INSERT OR IGNORE INTO r2_budget (id) VALUES (1);

-- Historical bytes remain conservative until verified maintenance reconciliation.
CREATE TABLE IF NOT EXISTS r2_live_puts (
 id TEXT PRIMARY KEY,
 bucket TEXT NOT NULL CHECK(bucket IN ('tv-bridge-private-files','tv-bridge-candidate-files')),
 object_key TEXT NOT NULL,
 bytes INTEGER NOT NULL CHECK(bytes>0)
);
CREATE INDEX IF NOT EXISTS r2_live_puts_by_object ON r2_live_puts(bucket,object_key);
CREATE TRIGGER IF NOT EXISTS r2_credit_deleted_put
AFTER DELETE ON r2_live_puts
BEGIN
 SELECT CASE WHEN NOT EXISTS (
   SELECT 1 FROM r2_budget WHERE id=1 AND reserved_bytes>=OLD.bytes
 ) THEN RAISE(ABORT,'invalid R2 credit') END;
 UPDATE r2_budget SET reserved_bytes=reserved_bytes-OLD.bytes WHERE id=1;
END;
