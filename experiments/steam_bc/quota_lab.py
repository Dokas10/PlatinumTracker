"""BC.0.2. Offline quota model. All time values are synthetic integer seconds."""
from contextlib import closing, contextmanager
from dataclasses import dataclass
import json
from pathlib import Path
import sqlite3

LIMIT = 90_000
EVENTS = {50_000: "warning", 75_000: "alert", LIMIT: "suspended"}
EXHAUSTED = "steam_quota_exhausted"


@dataclass
class Clock:
    now: int


class Provider:
    """A finite script. Never performs I/O or falls through to a real provider."""

    def __init__(self, *script):
        self.script = iter(script)
        self.calls = []

    def call(self, item):
        self.calls.append(item)
        result = next(self.script)
        if result not in ("success", "failed", "transient", "uncertain"):
            raise ValueError("Invalid fixture")
        return result


class Lab:
    def __init__(self, directory: Path, clock: Clock, *, origin: int, width: int):
        if type(width) is not int or width <= 0 or type(origin) is not int:
            raise ValueError("Explicit fixed test window required")
        self.path = directory / "bc02.sqlite"
        self.clock = clock
        with self.write() as db:
            db.execute("""CREATE TABLE IF NOT EXISTS quota(
                id INTEGER PRIMARY KEY CHECK(id=1), origin INTEGER, width INTEGER,
                floor INTEGER, used INTEGER NOT NULL CHECK(used BETWEEN 0 AND 90000))""")
            db.execute("INSERT OR IGNORE INTO quota VALUES(1,?,?,?,0)", (origin, width, origin))
            if db.execute("SELECT origin,width FROM quota").fetchone() != (origin, width):
                raise ValueError("Window mismatch")
            db.execute("""CREATE TABLE IF NOT EXISTS events(
                bucket INTEGER, kind TEXT, PRIMARY KEY(bucket,kind))""")
            db.execute("""CREATE TABLE IF NOT EXISTS cooldown(
                actor TEXT PRIMARY KEY, until INTEGER, consumed INTEGER)""")
            db.execute("""CREATE TABLE IF NOT EXISTS runs(
                actor TEXT, key TEXT, payload TEXT, result TEXT, PRIMARY KEY(actor,key))""")

    @contextmanager
    def write(self):
        with closing(sqlite3.connect(self.path, isolation_level=None)) as db:
            db.execute("PRAGMA synchronous=FULL")
            db.execute("BEGIN IMMEDIATE")
            try:
                yield db
                db.commit()
            finally:
                if db.in_transaction:
                    db.rollback()

    def _window(self, db):
        origin, width, floor, used = db.execute(
            "SELECT origin,width,floor,used FROM quota").fetchone()
        now = self.clock.now
        if type(now) is not int or now < floor:
            raise ValueError("Clock regression")
        bucket = (now - origin) // width
        if bucket != (floor - origin) // width:
            used = 0
        db.execute("UPDATE quota SET floor=?,used=?", (now, used))
        return now, bucket, used, origin + (bucket + 1) * width

    @staticmethod
    def _take(db, bucket, used):
        db.execute("UPDATE quota SET used=used+1")
        if used + 1 in EVENTS:
            db.execute("INSERT INTO events VALUES(?,?)", (bucket, EVENTS[used + 1]))

    def _reserve(self):
        with self.write() as db:
            _, bucket, used, _ = self._window(db)
            if used == LIMIT:
                return False
            self._take(db, bucket, used)
            return True

    def _admit(self, actor, key, payload, manual):
        # Admission and the first call share one durable reservation.
        with self.write() as db:
            old = db.execute("SELECT payload,result FROM runs WHERE actor=? AND key=?",
                             (actor, key)).fetchone()
            if old:
                if old[0] != payload:
                    return dict(http=409, error="idempotency_conflict")
                return json.loads(old[1]) if old[1] else dict(http=202, status="running")
            return self._start(db, actor, key, payload, manual)

    def _start(self, db, actor, key, payload, manual):
        now, bucket, used, end = self._window(db)
        if used == LIMIT:
            return dict(http=503, error=EXHAUSTED, retry_at=end)
        row = db.execute("SELECT until,consumed FROM cooldown WHERE actor=?", (actor,)).fetchone()
        bypass = bool(row and row[0] > now)
        if bypass and (not manual or row[1]):
            return dict(http=429, error="sync_cooldown", retry_at=row[0])
        db.execute("INSERT OR REPLACE INTO cooldown VALUES(?,?,?)", (actor, now + 900, bypass))
        db.execute("INSERT INTO runs VALUES(?,?,?,NULL)", (actor, key, payload))
        self._take(db, bucket, used)
        return None

    def run(self, actor, key, items, provider, *, manual=False):
        if type(items) not in (tuple, list) or type(manual) is not bool:
            raise ValueError("Invalid synthetic plan")
        items = tuple(items)
        if any(type(label) is not str or not label.strip() for label in (actor, key, *items)):
            raise ValueError("Expected nonempty synthetic labels")
        if not items or len(set(items)) != len(items) or (manual and len(items) != 1):
            raise ValueError("Invalid synthetic plan")
        reply = self._admit(actor, key, json.dumps([items, manual]), manual)
        if reply is not None:
            return reply
        outcomes = {}
        exhausted = False
        for index, item in enumerate(items):
            if exhausted or (index and not self._reserve()):
                exhausted = True
                outcomes[item] = dict(status="not_processed", reason=EXHAUSTED)
                continue
            result = provider.call(item)
            if result == "transient":
                if self._reserve():
                    result = provider.call(item)
                else:
                    exhausted = True
                    outcomes[item] = dict(status="failed", reason=EXHAUSTED)
                    continue
            if result == "success":
                outcomes[item] = dict(status="success")
            else:
                outcomes[item] = dict(status="failed", reason=result)
        count = sum(row["status"] == "success" for row in outcomes.values())
        status = "completed" if count == len(items) else "partially_completed" if count else "failed"
        reply = dict(http=200, status=status, items=outcomes)
        with self.write() as db:
            db.execute("UPDATE runs SET result=? WHERE actor=? AND key=?",
                       (json.dumps(reply), actor, key))
        return reply
