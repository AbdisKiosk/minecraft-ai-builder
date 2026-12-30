import gzip
import sys
import tempfile
import unittest
from datetime import datetime, timezone
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import db_backup  # noqa: E402


class DbBackupTest(unittest.TestCase):
    def test_url(self):
        self.assertEqual((["--host=db", "--port=3307", "--user=me", "--protocol=TCP"], "p@ss", "panel"),
                         db_backup.parse_url("mysql://me:p%40ss@db:3307/panel"))
        for bad in (None, "", "postgres://a:b@c/d", "mysql://a:b@c/", "mysql://a:b@c/x;y"):
            with self.assertRaises(db_backup.BackupError):
                db_backup.parse_url(bad)

    def test_only_a_whole_dump_counts(self):
        with tempfile.TemporaryDirectory() as d:
            whole, cut, broken = (Path(d) / n for n in ("whole", "cut", "broken"))
            whole.write_bytes(gzip.compress(b"INSERT;\n" * 5000 + b"-- Dump completed on 2026-12-30\n"))
            cut.write_bytes(gzip.compress(b"INSERT;\n" * 5000))
            broken.write_bytes(whole.read_bytes()[:-20])
            self.assertEqual([True, False, False], [db_backup.ended(f) for f in (whole, cut, broken)])

    def test_expiry_keeps_the_newest_and_other_files(self):
        old, older, new = (f"aibuilder-{d}T030000Z.sql.gz" for d in ("20261101", "20261001", "20261229"))
        now = datetime(2026, 12, 30, 3, tzinfo=timezone.utc)
        self.assertEqual([older, old], db_backup.expired([new, old, "notes.txt", older, "other-20200101T000000Z.sql.gz"], 30, now))
        self.assertEqual([], db_backup.expired([older], 30, now))


if __name__ == "__main__":
    unittest.main()
