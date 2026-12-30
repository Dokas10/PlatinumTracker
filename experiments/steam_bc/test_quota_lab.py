from concurrent.futures import ThreadPoolExecutor
from contextlib import contextmanager
from pathlib import Path
import sqlite3
from tempfile import TemporaryDirectory
from threading import Barrier
import unittest
from unittest.mock import patch

from quota_lab import Clock, EXHAUSTED, Lab, Provider


class QuotaTest(unittest.TestCase):
    def setUp(self):
        tmp = TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        self.clock = Clock(110)
        self.lab = self.reopen()

    def reopen(self):
        return Lab(self.root, self.clock, origin=100, width=3600)

    def seed(self, used):
        with self.lab.write() as db:
            db.execute("UPDATE quota SET used=?", (used,))

    def rows(self, sql):
        with self.lab.write() as db:
            return db.execute(sql).fetchall()

    def used(self):
        return self.rows("SELECT used FROM quota")[0][0]

    def test_thresholds_and_retry_before_dispatch(self):
        for threshold, kind in ((50000, "warning"), (75000, "alert"), (90000, "suspended")):
            with self.subTest(threshold=threshold):
                self.seed(threshold - 2)
                seen = []

                class Probe(Provider):
                    def call(inner, item):
                        seen.append(self.used())
                        return super().call(item)

                p = Probe("transient", "success")
                result = self.reopen().run(kind, "key", ["game"], p)
                self.assertEqual(result["status"], "completed")
                self.assertEqual(seen, [threshold - 1, threshold])
                self.assertEqual(self.rows("SELECT kind FROM events ORDER BY rowid DESC LIMIT 1"), [(kind,)])
        self.assertEqual(len(self.rows("SELECT * FROM events")), 3)

    def test_race_for_last_reservation(self):
        self.seed(89999)
        barrier = Barrier(6)

        def worker(n):
            lab = self.reopen()
            p = Provider("success")
            barrier.wait(timeout=10)
            return lab.run(str(n), "one", ["game"], p)["http"], len(p.calls)

        with ThreadPoolExecutor(max_workers=6) as pool:
            outcomes = list(pool.map(worker, range(6)))
        self.assertCountEqual(outcomes, [(200, 1)] + [(503, 0)] * 5)
        self.assertEqual(self.used(), 90000)
        self.assertEqual(self.rows("SELECT * FROM events"), [(0, "suspended")])
        self.assertEqual(len(self.rows("SELECT * FROM runs")), 1)
        self.assertEqual(len(self.rows("SELECT * FROM cooldown")), 1)

    def test_preflight_does_not_spend_bypass_or_cooldown(self):
        self.clock.now = 3698
        self.seed(89999)
        self.lab.run("a", "initial", ["library"], Provider("success"))
        self.clock.now += 1
        p = Provider()
        for actor in ("a", "b"):
            reply = self.reopen().run(actor, "manual", ["game"], p, manual=True)
            self.assertEqual(reply, dict(http=503, error=EXHAUSTED, retry_at=3700))
        self.assertFalse(p.calls)
        self.assertEqual(self.rows("SELECT * FROM cooldown"), [("a", 4598, 0)])
        self.assertEqual(len(self.rows("SELECT * FROM runs")), 1)
        self.clock.now = 3700
        self.reopen().run("a", "manual", ["game"], Provider("success"), manual=True)
        self.assertEqual(self.rows("SELECT * FROM cooldown"), [("a", 4600, 1)])
        self.assertEqual(self.used(), 1)
        denial = self.lab.run("a", "again", ["game"], p, manual=True)
        self.assertEqual(denial, dict(http=429, error="sync_cooldown", retry_at=4600))
        self.assertEqual(self.used(), 1)

    def test_partial_and_replay_after_restart(self):
        self.seed(89999)
        p = Provider("success")
        args = ("a", "k", ["library", "one", "two"], p)
        reply = self.lab.run(*args)
        self.assertEqual(reply["status"], "partially_completed")
        self.assertEqual(reply["items"]["library"], dict(status="success"))
        for game in ("one", "two"):
            self.assertEqual(reply["items"][game], dict(status="not_processed", reason=EXHAUSTED))
        self.assertEqual(self.reopen().run(*args), reply)
        self.assertEqual(self.lab.run("a", "k", ["other"], p)["http"], 409)
        self.assertEqual(p.calls, ["library"])
        self.assertEqual(self.rows("SELECT * FROM cooldown"), [("a", 1010, 0)])

    def test_retry_denied_preserves_original_success_and_bypass(self):
        self.seed(89998)
        old = self.lab.run("a", "first", ["game"], Provider("success"))
        self.clock.now += 1
        p = Provider("transient")
        result = self.lab.run("a", "second", ["game"], p, manual=True)
        self.assertEqual(result["status"], "failed")
        self.assertEqual(result["items"]["game"], dict(status="failed", reason=EXHAUSTED))
        self.assertEqual(self.rows("SELECT * FROM cooldown"), [("a", 1011, 1)])
        self.assertEqual(self.reopen().run("a", "first", ["game"], p), old)
        self.assertEqual(p.calls, ["game"])

    def test_uncertain_provider_and_retry_limit(self):
        for actor, script in (("x", ("uncertain",)), ("y", ("transient", "transient"))):
            p = Provider(*script)
            result = self.lab.run(actor, "k", ["game"], p)
            self.assertEqual(result["status"], "failed")
            self.assertEqual(self.reopen().run(actor, "k", ["game"], p), result)
            self.assertEqual(len(p.calls), len(script))
        self.assertEqual(self.used(), 3)

    def test_rollback_includes_admission_and_event(self):
        self.seed(49999)
        with self.lab.write() as db:
            db.execute("""CREATE TRIGGER reject_event AFTER INSERT ON events
                       BEGIN SELECT RAISE(ABORT,'synthetic failure'); END""")
        p = Provider()
        with self.assertRaises(sqlite3.IntegrityError):
            self.lab.run("a", "k", ["game"], p)
        self.assertEqual(self.used(), 49999)
        for table in ("runs", "events", "cooldown"):
            self.assertFalse(self.rows("SELECT * FROM " + table))
        self.assertFalse(p.calls)

    def test_lost_commit_ack_never_dispatch_or_refund(self):
        self.seed(89999)
        write = self.lab.write

        @contextmanager
        def lost_ack():
            with write() as db:
                yield db
            raise sqlite3.OperationalError("synthetic acknowledgement lost")

        p = Provider()
        with patch.object(self.lab, "write", lost_ack), self.assertRaises(sqlite3.OperationalError):
            self.lab.run("a", "k", ["game"], p)
        self.assertEqual(self.reopen().run("a", "k", ["game"], p)["http"], 202)
        self.assertEqual(self.used(), 90000)
        self.assertFalse(p.calls)

    def test_window_guard(self):
        self.lab.run("a", "k", ["game"], Provider("success"))
        with self.assertRaises(ValueError):
            Lab(self.root, self.clock, origin=100, width=3601)
        self.clock.now -= 1
        with self.assertRaises(ValueError):
            self.reopen().run("b", "k", ["game"], Provider())
        self.assertEqual(self.used(), 1)

    def test_second_client_exhausts_quota_between_items(self):
        self.seed(89998)
        second = self.reopen()

        class Interleaved(Provider):
            def call(inner, item):
                second.run("b", "other", ["game"], Provider("success"))
                return super().call(item)

        p = Interleaved("success")
        result = self.lab.run("a", "initial", ["library", "game"], p)
        self.assertEqual(p.calls, ["library"])
        self.assertEqual(result["status"], "partially_completed")
        self.assertEqual(result["items"]["game"], dict(status="not_processed", reason=EXHAUSTED))
        self.assertEqual(self.used(), 90000)

    def test_persistence_across_interpreter_exit(self):
        import subprocess
        import sys

        self.seed(89999)
        script = """
import sys
sys.path.insert(0, sys.argv[1])
from quota_lab import Clock, Lab, Provider, Path
lab = Lab(Path(sys.argv[2]), Clock(110), origin=100, width=3600)
print(lab.run("child", "last", ["game"], Provider("success"))["status"])
"""
        proc = subprocess.run([sys.executable, "-I", "-S", "-B", "-c", script,
                               str(Path(__file__).resolve().parent), str(self.root)],
                              check=True, capture_output=True, text=True, timeout=15)
        self.assertEqual(proc.stdout.strip(), "completed")
        reopened = self.reopen()
        self.assertEqual(reopened.run("child", "last", ["game"], Provider())["status"], "completed")
        self.assertEqual(reopened.run("other", "new", ["game"], Provider())["http"], 503)
        self.assertEqual(self.used(), 90000)

    def test_replay_preserves_distinct_labels(self):
        for items in ([620], [620, "620"], [" "], "620"):
            with self.subTest(items=items), self.assertRaises(ValueError):
                self.lab.run("a", "key", items, Provider())
        self.assertEqual(self.used(), 0)
        labels = ["620", "0620"]
        reply = self.lab.run("a", "key", labels, Provider("success", "failed"))
        replay = self.reopen().run("a", "key", labels, Provider())
        self.assertEqual(reply, replay)
        self.assertEqual(replay["items"]["620"]["status"], "success")
        self.assertEqual(replay["items"]["0620"]["status"], "failed")
        self.assertEqual(self.used(), 2)
