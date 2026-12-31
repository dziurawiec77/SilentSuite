#!/usr/bin/env python3
"""Exercise the actual ADD TABLE statements and restore transaction semantics in host SQLite."""

from pathlib import Path
import re
import sqlite3

SOURCE = Path(__file__).resolve().parents[1] / "app/src/main/java/com/silentpocket/app/data/VaultDb.kt"
MIGRATION = re.findall(r'db\.execSQL\("([^"]+)"\)', SOURCE.read_text())
assert len(MIGRATION) == 3

db = sqlite3.connect(":memory:")
db.executescript(
    """
    CREATE TABLE notes (id TEXT NOT NULL PRIMARY KEY, header BLOB NOT NULL, body BLOB NOT NULL);
    CREATE TABLE folders (id TEXT NOT NULL PRIMARY KEY, record BLOB NOT NULL);
    INSERT INTO notes VALUES ('original', x'010203', x'040506');
    INSERT INTO folders VALUES ('original', x'070809');
    PRAGMA user_version=1;
    """
)
with db:
    for statement in MIGRATION:
        db.execute(statement)
    db.execute("PRAGMA user_version=2")
assert db.execute("SELECT id, hex(header), hex(body) FROM notes").fetchall() == [("original", "010203", "040506")]
assert db.execute("SELECT hex(record) FROM folders").fetchall() == [("070809",)]
assert {name for (name,) in db.execute("SELECT name FROM sqlite_master WHERE type='table'")} == {
    "notes", "folders", "vault_files", "vault_folders", "vault_state",
}
print("Migration SQL preserves stage 1 rows: PASS")

with db:
    db.execute("INSERT INTO vault_files VALUES ('original', x'1011')")
    db.execute("INSERT INTO vault_folders VALUES ('original', x'1213')")
    db.execute("INSERT INTO vault_state VALUES ('last_backup', '1')")

try:
    with db:
        for table in ("notes", "folders", "vault_files", "vault_folders"):
            db.execute(f"DELETE FROM {table}")
        db.execute("INSERT INTO notes VALUES ('new', x'0000', x'0101')")
        db.execute("INSERT INTO vault_files VALUES ('new', x'0202')")
        db.execute("INSERT INTO vault_state VALUES ('restore_settings', 'AMOLED|IMMEDIATE|true')")
        raise InterruptedError("Simulated interruption before commit")
except InterruptedError:
    pass

for table in ("notes", "folders", "vault_files", "vault_folders"):
    assert db.execute(f"SELECT id FROM {table}").fetchall() == [("original",)]
assert db.execute("SELECT value FROM vault_state WHERE name='restore_settings'").fetchall() == []
print("SQLite transaction rolls back replacement and pending preferences on interruption: PASS")
db.close()
