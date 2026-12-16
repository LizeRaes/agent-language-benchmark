import json
from pathlib import Path
import sqlite3
import tempfile
import unittest

from share_data import build, check_tree, Sanitizer


class ShareableDataTest(unittest.TestCase):
    def test_scanner_detects_a_deleted_key_in_sqlite_pages(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "old.sqlite"
            with sqlite3.connect(path) as db:
                db.execute("PRAGMA secure_delete = OFF")
                db.execute("CREATE TABLE diagnostics (message TEXT)")
                db.execute("INSERT INTO diagnostics VALUES (?)", ("Deleted historical diagnostic ghp_ExampleDeletedToken1234567890",))
                db.execute("INSERT INTO diagnostics VALUES ('Kept diagnostic')")
                db.commit()
                db.execute("DELETE FROM diagnostics WHERE rowid = 1")
            self.assertIn(b"ghp_ExampleDeletedToken1234567890", path.read_bytes())
            self.assertTrue(Sanitizer().database_bytes_contain_sensitive_text(path))

    def test_existing_database_artifact_and_backup_are_cleaned(self):
        sanitizer = Sanitizer(["Fictional Operator"])
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            source = root / "data"
            filename = "artifacts/run-id/stdout.log"
            (source / filename).parent.mkdir(parents=True)
            credential = "ghp_ExampleSyntheticToken1234567890"
            (source / filename).write_text(
                "Fictional Operator " + credential + "\n"
                "-----BEGIN PRIVATE KEY-----\nseeded-private-body\n-----END PRIVATE KEY-----\n"
            )
            (source / "artifacts/run-id/raw.bin").write_bytes(b"\x00\x01")
            with sqlite3.connect(source / "alb.sqlite") as db:
                db.executescript("""
                    CREATE TABLE runs (id TEXT PRIMARY KEY, config_json TEXT NOT NULL, workspace_path TEXT);
                    CREATE TABLE artifacts (
                        run_id TEXT REFERENCES runs(id), kind TEXT, path TEXT, bytes INTEGER, sha256 TEXT,
                        PRIMARY KEY(run_id, kind)
                    );
                """)
                db.execute("INSERT INTO runs VALUES (?, ?, ?)", (
                    "run-id", json.dumps({"model": "chosen-model", "password": "seeded-pass", "home": "/Users/synthetic/home"}),
                    "/Users/synthetic/data/workspaces/run-id/agent",
                ))
                db.execute("INSERT INTO artifacts VALUES (?, ?, ?, ?, ?)", ("run-id", "stdout", filename, 1, "old"))
            (source / "backups").mkdir()
            (source / "backups/alb-2026-01-01.sqlite").write_bytes((source / "alb.sqlite").read_bytes())
            self.assertTrue(check_tree(source, sanitizer))
            destination = root / "checked"
            report = build(source, destination, sanitizer)
            self.assertEqual(0, report["withheldArtifactReferences"])
            self.assertEqual(1, report["omittedEntries"]["unsupported artifact file"])
            self.assertFalse(check_tree(destination, sanitizer))
            with sqlite3.connect(destination / "alb.sqlite") as db:
                config, workspace = db.execute("SELECT config_json, workspace_path FROM runs").fetchone()
            self.assertEqual("chosen-model", json.loads(config)["model"])
            self.assertEqual("***", json.loads(config)["password"])
            self.assertEqual("workspaces/run-id/agent", workspace)
            self.assertNotIn(credential, (destination / filename).read_text())
            self.assertIn(credential, (source / filename).read_text())
