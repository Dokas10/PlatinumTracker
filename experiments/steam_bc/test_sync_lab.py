"""Synthetic event schedules. No sleeps, sockets or user data."""
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from tempfile import TemporaryDirectory
from threading import Event
import unittest
from uuid import UUID

from quota_lab import Clock, EXHAUSTED
from sync_lab import Sync, Script, Step, LIBRARY


def uid(n):
    return str(UUID(int=n))


A, B = uid(101), uid(102)
OK = Step()


class ScheduleTest(unittest.TestCase):
    def setUp(self):
        tmp = TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.directory = Path(tmp.name)
        self.clock = Clock(100000)
        self.lab = self.reopen()
        self.exec("INSERT INTO actors VALUES(?),(?)", A, B)

    def reopen(self):
        return Sync(self.directory, self.clock, origin=0, width=200000)

    def exec(self, sql, *params):
        with self.lab.write() as db:
            return db.execute(sql, params).fetchall()

    def games(self, labels, actor=A, warm=False):
        for pos, game in enumerate(labels):
            self.exec("INSERT INTO games VALUES(?,?,?,'active',1,1,NULL)", actor, game, pos)
            if warm:
                self.exec("INSERT INTO schemas VALUES(?,?)", game, self.clock.now)

    def test_cold_then_shared_warm_then_expired(self):
        self.games("ab")
        self.games("a", B)
        p = Script(*([OK] * 5))
        reply = self.lab.sync(A, uid(1), p)
        self.assertEqual(reply["elapsed"], 5)
        self.assertEqual([x[0] for x in p.calls], [(LIBRARY, LIBRARY), ("schema", "a"),
                         ("player", "a"), ("schema", "b"), ("player", "b")])
        self.assertEqual(self.exec("SELECT count(*) FROM snapshots WHERE actor=?", B), [(0,)])
        p = Script(OK)
        self.lab.sync(B, uid(1), p, "add", "a")
        self.assertEqual(p.calls, [(("player", "a"), 100005, 5)])
        self.clock.now = 100002 + 86400
        p = Script(OK, OK)
        self.lab.sync(A, uid(2), p, "reactivate", "a")
        self.assertEqual(p.calls[0][0], ("schema", "a"))

    def test_expiry_during_call_preserves_snapshot(self):
        self.games("a", warm=True)
        self.lab.sync(A, uid(1), Script(OK), "add", "a")
        self.clock.now = 186399
        reply = self.lab.sync(A, uid(2), Script(OK), "manual", "a")
        self.assertEqual(reply["items"]["a"], dict(status="failed", reason="stale"))
        self.assertEqual(self.exec("SELECT version,observed FROM snapshots"), [(1, 100001)])

    def test_priority_and_restart(self):
        self.games("abcd", warm=True)
        for label in "ab":
            self.exec("INSERT INTO snapshots VALUES(?,?,1,0,'old')", A, label)
        self.exec("UPDATE games SET attempt=CASE game WHEN 'a' THEN 5 WHEN 'b' THEN 2 ELSE 8 END")
        p = Script(*([OK] * 5))
        self.reopen().sync(A, uid(1), p)
        self.assertEqual([x[0][1] for x in p.calls], [LIBRARY, "c", "d", "b", "a"])
        self.assertEqual(self.exec("SELECT game,attempt FROM games ORDER BY position"),
                         [("a", 100004), ("b", 100003), ("c", 100001), ("d", 100002)])

    def test_exact_deadline(self):
        self.games("abcd")
        p = Script(*([Step(5)] * 6))
        reply = self.lab.sync(A, uid(1), p)
        self.assertEqual(reply["elapsed"], 30)
        self.assertEqual(reply["status"], "partially_completed")
        self.assertEqual([c[1] - 100000 for c in p.calls], [0, 5, 10, 15, 20, 25])
        self.assertEqual(self.exec("SELECT used FROM quota"), [(6,)])
        self.assertEqual(reply["items"]["b"]["status"], "success")
        for game in "cd":
            self.assertEqual(reply["items"][game], dict(status="not_processed", reason="deadline"))

    def test_exact_retry_budget(self):
        self.games("abcd")
        p = Script(*([Step(5)] * 4), Step(6), Step(5))
        reply = self.lab.sync(A, uid(1), p)
        self.assertEqual(reply["elapsed"], 30)
        self.assertEqual(p.calls[-1], (("player", "b"), 100025, 5))
        self.assertEqual(reply["items"]["b"]["status"], "success")
        self.assertEqual(reply["items"]["c"]["status"], "not_processed")

    def test_short_budget_first_call_clipped_no_retry(self):
        self.games("abcd")
        p = Script(*([Step(5)] * 5), Step(2, "transient"), Step(4))
        reply = self.lab.sync(A, uid(1), p)
        self.assertEqual(reply["elapsed"], 30)
        self.assertEqual(reply["items"]["c"]["status"], "failed")
        self.assertEqual(p.calls[-1], (("schema", "d"), 100027, 3))
        self.assertEqual(reply["items"]["d"]["status"], "timed_out")
        self.assertEqual(len(p.calls), 7)

    def test_retry_limit_and_snapshot_history(self):
        self.games("a", warm=True)
        self.lab.sync(A, uid(1), Script(OK, OK))
        old = self.exec("SELECT * FROM snapshots")
        for n, result in enumerate(("private", "unavailable"), 2):
            self.clock.now += 900
            p = Script(Step(1, result), Step(9), Step(10))
            reply = self.reopen().sync(A, uid(n), p)
            self.assertEqual(reply["status"], "failed")
            self.assertEqual(reply["items"][LIBRARY], dict(status="failed", reason=result))
            self.assertEqual(reply["items"]["a"]["status"], "timed_out")
            self.assertTrue(reply["stale"])
            self.assertEqual((reply["snapshot_id"], reply["observed"]), (1, 100001))
            self.assertEqual(self.exec("SELECT * FROM snapshots"), old)
            self.assertEqual(len(p.calls), 3)
        self.clock.now += 900
        self.assertEqual(self.lab.sync(A, uid(4), Script(OK, OK))["snapshot_id"], 2)

    def test_quota_exhaustion_and_replay(self):
        self.games("ab", warm=True)
        self.exec("UPDATE quota SET used=89998")
        p = Script(OK, Step(1, "transient"))
        reply = self.lab.sync(A, uid(1), p)
        self.assertEqual(reply["status"], "partially_completed")
        self.assertEqual(reply["items"]["a"], dict(status="failed", reason=EXHAUSTED))
        self.assertEqual(reply["items"]["b"], dict(status="not_processed", reason=EXHAUSTED))
        self.assertEqual(self.reopen().sync(A, uid(1), p), reply)
        self.assertEqual(self.lab.sync(A, uid(2), p, "manual", "a")["http"], 503)
        self.assertEqual(self.exec("SELECT consumed FROM cooldown"), [(0,)])
        self.assertEqual(self.exec("SELECT version FROM snapshots"), [(1,)])
        self.assertEqual(self.exec("SELECT used FROM quota"), [(90000,)])

    def test_manual_bypass_and_persisted_reactivation(self):
        self.games("a", warm=True)
        self.exec("UPDATE games SET state='paused'")
        self.lab.sync(A, uid(1), Script(OK))
        self.exec("UPDATE games SET state='active'")
        self.assertEqual(self.lab.sync(A, uid(2), Script(), "reactivate", "a")["http"], 429)
        self.assertEqual(self.exec("SELECT state FROM games"), [("active",)])
        self.clock.now = 100899
        self.exec("UPDATE games SET state='archived'")
        self.lab.sync(A, uid(3), Script(OK), "manual", "a")
        self.assertEqual(self.exec("SELECT state FROM games"), [("archived",)])
        self.clock.now = 101798
        self.assertEqual(self.lab.sync(A, uid(4), Script(), "manual", "a"),
                         dict(http=429, error="sync_cooldown", retry_at=101799))
        self.clock.now += 1
        self.exec("UPDATE games SET state='paused'")
        self.assertEqual(self.lab.sync(A, uid(5), Script(OK), "manual", "a")["http"], 200)

    def test_pause_remove_support_and_ownership_rechecked(self):
        self.games("abcd", warm=True)

        def change():
            self.exec("UPDATE games SET state='paused' WHERE game='a'")
            self.exec("DELETE FROM games WHERE game='b'")
            self.exec("UPDATE games SET owned=0 WHERE game='c'")
            self.exec("UPDATE games SET supported=0 WHERE game='d'")

        p = Script(OK, Step(1, "transient", change))
        reply = self.lab.sync(A, uid(1), p)
        self.assertEqual(len(p.calls), 2)
        self.assertEqual(reply["items"]["a"], dict(status="failed", reason="transient"))
        for game in "bcd":
            self.assertEqual(reply["items"][game], dict(status="not_processed", reason="ineligible"))
        self.assertEqual(self.exec("SELECT count(*) FROM games"), [(3,)])
        with self.assertRaises(ValueError):
            self.lab.sync(A, uid(2), Script(), "manual", "b")

    def test_removal_during_player_call_does_not_restore_tracking(self):
        self.games("ab", warm=True)
        remove = lambda: self.exec("DELETE FROM games WHERE game='a'")
        reply = self.lab.sync(A, uid(1), Script(OK, Step(during=remove), OK))
        self.assertEqual(reply["status"], "completed")
        self.assertEqual(self.exec("SELECT game FROM games"), [("b",)])
        self.assertEqual(self.exec("SELECT observed FROM snapshots WHERE game='a'"), [(100002,)])

    def test_deletion_fences_inflight_and_pending_items(self):
        self.games("ab")
        self.lab.sync(B, uid(1), Script(OK))
        p = Script(OK, OK, Step(during=lambda: self.reopen().delete(A)))
        reply = self.lab.sync(A, uid(1), p)
        self.assertNotIn("snapshot_id", reply)
        for game in "ab":
            self.assertEqual(reply["items"][game], dict(status="not_processed", reason="deleted"))
        for table in ("actors", "games", "runs", "snapshots", "cooldown"):
            self.assertFalse(self.exec(f"SELECT 1 FROM {table} WHERE actor=?", A))
        self.assertEqual(self.exec("SELECT actor FROM snapshots"), [(B,)])
        self.assertEqual(self.exec("SELECT used FROM quota"), [(4,)])
        with self.assertRaises(ValueError):
            self.lab.sync(A, uid(1), Script())

    def test_concurrent_clients_and_uuid_isolation(self):
        self.games("a", warm=True)
        entered, release = Event(), Event()

        def wait():
            entered.set()
            self.assertTrue(release.wait(10))

        p = Script(Step(during=wait))
        client = self.reopen()
        with ThreadPoolExecutor(max_workers=1) as pool:
            future = pool.submit(self.lab.sync, A, uid(1), p, "manual", "a")
            try:
                self.assertTrue(entered.wait(10))
                for key in (uid(1), uid(2)):
                    pending = client.sync(A, key, Script(), "manual", "a")
                    self.assertEqual((pending["http"], pending["run"]), (202, uid(1)))
                self.assertEqual(client.sync(A, uid(3), Script())["error"], "sync_in_progress")
                self.assertEqual(client.sync(A, uid(1), Script())["error"], "idempotency_conflict")
                self.assertEqual(client.sync(B, uid(1), Script(Step(0)))["status"], "completed")
            finally:
                release.set()
            reply = future.result()
        self.assertEqual(client.sync(A, uid(2), Script(), "manual", "a"), reply)
        self.assertEqual(self.exec("SELECT used FROM quota"), [(2,)])

    def test_no_snapshot_is_not_empty_or_stale(self):
        reply = self.lab.sync(A, uid(1), Script(Step(result="private")))
        self.assertEqual(reply["status"], "failed")
        for field in ("snapshot_id", "observed", "stale"):
            self.assertIsNone(reply[field])
        self.assertFalse(self.exec("SELECT * FROM snapshots"))

    def test_pause_between_schema_and_player_continues_next_game(self):
        self.games("ab")
        pause = lambda: self.exec("UPDATE games SET state='paused' WHERE game='a'")
        p = Script(OK, Step(during=pause), OK, OK)
        reply = self.lab.sync(A, uid(1), p)
        self.assertEqual(reply["items"]["a"]["status"], "not_processed")
        self.assertEqual(reply["items"]["b"]["status"], "success")
        self.assertEqual([x[0] for x in p.calls], [(LIBRARY, LIBRARY), ("schema", "a"),
                                                ("schema", "b"), ("player", "b")])
        self.assertEqual(self.exec("SELECT used FROM quota"), [(4,)])

    def test_deletion_during_library_prevents_all_further_work(self):
        self.games("a")
        p = Script(Step(during=lambda: self.lab.delete(A)))
        reply = self.lab.sync(A, uid(1), p)
        self.assertEqual(reply["status"], "failed")
        self.assertEqual(reply["items"][LIBRARY], dict(status="not_processed", reason="deleted"))
        self.assertEqual(reply["items"]["a"], dict(status="not_processed", reason="deleted"))
        self.assertFalse(self.exec("SELECT * FROM snapshots"))
        self.assertEqual(len(p.calls), 1)

    def test_removed_before_retry_preserves_timeout(self):
        self.games("ab", warm=True)
        remove = lambda: self.exec("DELETE FROM games WHERE game='a'")
        p = Script(OK, Step(6, during=remove), OK)
        reply = self.lab.sync(A, uid(1), p)
        self.assertEqual(reply["items"]["a"], dict(status="timed_out"))
        self.assertEqual(reply["items"]["b"], dict(status="success"))
        self.assertEqual([x[0][1] for x in p.calls], [LIBRARY, "a", "b"])
        self.assertEqual(self.exec("SELECT used FROM quota"), [(3,)])
