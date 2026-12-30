"""BC.0.3. Discrete-event simulation, no HTTP or real time."""
from dataclasses import dataclass
import json
from uuid import UUID

from evidence import Player, Schema, Status, assess
from quota_lab import Lab, EXHAUSTED, LIMIT

LIBRARY = "library"


@dataclass(frozen=True)
class Step:
    seconds: int = 1
    result: str = "success"
    during: object = None


class Script:
    """One finite script per run. Hooks occur after dispatch, before delivery."""

    def __init__(self, *steps):
        self.steps = iter(steps)
        self.calls = []

    def call(self, clock, label, timeout):
        step = next(self.steps)
        assert 0 < timeout <= 5 and type(step.seconds) is int and step.seconds >= 0
        self.calls.append((label, clock.now, timeout))
        clock.now += min(timeout, step.seconds)
        if step.during:
            step.during()
        return "timed_out" if step.seconds > timeout else step.result


def eligible(db, actor, game, trigger):
    if game == LIBRARY:
        return trigger == "open"
    row = db.execute("""SELECT state FROM games WHERE actor=? AND game=?
                        AND owned=1 AND supported=1""", (actor, game)).fetchone()
    return bool(row and (row[0] == "active" or trigger == "manual" and row[0] in ("paused", "archived")))


def active(db, actor):
    return db.execute("SELECT 1 FROM actors WHERE actor=?", (actor,)).fetchone() is not None


def skipped(reason):
    return dict(status="not_processed", reason=reason)


class Sync(Lab):
    def __init__(self, *args, **kwargs):
        super().__init__(*args, **kwargs)
        with self.write() as db:
            db.execute("CREATE TABLE IF NOT EXISTS actors(actor TEXT PRIMARY KEY)")
            db.execute("""CREATE TABLE IF NOT EXISTS games(
                actor TEXT, game TEXT, position INTEGER, state TEXT, owned INTEGER,
                supported INTEGER, attempt INTEGER, PRIMARY KEY(actor,game))""")
            db.execute("CREATE TABLE IF NOT EXISTS schemas(game TEXT PRIMARY KEY, fetched INTEGER)")
            db.execute("""CREATE TABLE IF NOT EXISTS snapshots(
                actor TEXT, game TEXT, version INTEGER, observed INTEGER, value TEXT,
                PRIMARY KEY(actor,game))""")

    def delete(self, actor):
        with self.write() as db:
            for table in ("actors", "games", "snapshots", "runs", "cooldown"):
                db.execute(f"DELETE FROM {table} WHERE actor=?", (actor,))

    def sync(self, actor, key, provider, trigger="open", target=None):
        actor, key = str(UUID(actor)), str(UUID(key))
        if trigger not in ("open", "add", "reactivate", "manual"):
            raise ValueError("Invalid trigger")
        if (trigger == "open") != (target is None) or target == LIBRARY:
            raise ValueError("Invalid target")
        payload = json.dumps([trigger, target])
        with self.write() as db:
            if not active(db, actor):
                raise ValueError("Inactive fixture")
            old = db.execute("SELECT payload,result FROM runs WHERE actor=? AND key=?",
                             (actor, key)).fetchone()
            if old and old[0] != payload:
                return dict(http=409, error="idempotency_conflict")
            if old and old[1]:
                return json.loads(old[1])
            running = db.execute("""SELECT key,payload FROM runs WHERE actor=? AND result IS NULL
                                    ORDER BY rowid LIMIT 1""", (actor,)).fetchone()
            if running:
                if running[1] != payload:
                    return dict(http=409, error="sync_in_progress")
                if not old:
                    db.execute("INSERT INTO runs VALUES(?,?,?,NULL)", (actor, key, payload))
                return dict(http=202, run=running[0], status_url="/lab/runs/" + running[0])
            if target is None:
                games = db.execute("""SELECT g.game FROM games g WHERE g.actor=? AND g.state='active'
                    AND g.supported=1 AND g.owned=1 ORDER BY NOT EXISTS (
                    SELECT 1 FROM snapshots s WHERE s.actor=g.actor AND s.game=g.game) DESC,
                    g.attempt, g.position""", (actor,))
                plan = [LIBRARY] + [row[0] for row in games]
            elif eligible(db, actor, target, trigger):
                plan = [target]
            else:
                raise ValueError("Ineligible fixture")
            start = self.clock.now
            denied = self._start(db, actor, key, payload, trigger == "manual")
            if denied:
                return denied
        run = Execution(self, actor, trigger, provider, start + 30)
        items = {game: run.item(game) for game in plan}
        with self.write() as db:
            successes = sum(item["status"] == "success" for item in items.values())
            status = "completed" if successes == len(plan) else "partially_completed" if successes else "failed"
            reply = dict(http=200, run=key, status=status, items=items, elapsed=self.clock.now - start)
            if active(db, actor):
                snapshot = db.execute("SELECT version,observed FROM snapshots WHERE actor=? AND game=?",
                                      (actor, LIBRARY)).fetchone()
                if snapshot:
                    reply.update(snapshot_id=snapshot[0], observed=snapshot[1])
                if LIBRARY in items:
                    if snapshot:
                        reply["stale"] = items[LIBRARY]["status"] != "success"
                    else:
                        reply.update(snapshot_id=None, observed=None, stale=None)
                db.execute("UPDATE runs SET result=? WHERE actor=? AND result IS NULL",
                           (json.dumps(reply), actor))
            return reply


@dataclass
class Execution:
    lab: Sync
    actor: str
    trigger: str
    provider: Script
    deadline: int
    first: bool = True
    exhausted: bool = False

    def item(self, game):
        if game == LIBRARY:
            return self.fetch(game, LIBRARY)
        with self.lab.write() as db:
            cached = db.execute("SELECT fetched FROM schemas WHERE game=?", (game,)).fetchone()
        if not cached or not 0 <= self.lab.clock.now - cached[0] < 86400:
            schema = self.fetch(game, "schema")
            if schema["status"] != "success":
                return schema
        return self.fetch(game, "player")

    def fetch(self, game, kind):
        clock = self.lab.clock
        for attempt in range(2):
            with self.lab.write() as db:
                if not active(db, self.actor):
                    return skipped("deleted")
                if not eligible(db, self.actor, game, self.trigger):
                    return failure if attempt else skipped("ineligible")
                left = self.deadline - clock.now
                if left <= 0 or (attempt and left < 5):
                    return failure if attempt else skipped("deadline")
                if not self.first:
                    _, bucket, used, _ = self.lab._window(db)
                    if self.exhausted or used == LIMIT:
                        self.exhausted = True
                        if attempt:
                            return dict(status=failure["status"], reason=EXHAUSTED)
                        return skipped(EXHAUSTED)
                    self.lab._take(db, bucket, used)
                self.first = False
                if game != LIBRARY:
                    db.execute("UPDATE games SET attempt=? WHERE actor=? AND game=?",
                               (clock.now, self.actor, game))
            result = self.provider.call(clock, (kind, game), min(5, left))
            with self.lab.write() as db:
                if not active(db, self.actor):
                    return skipped("deleted")
                if result == "success":
                    return self.save(db, game, kind, clock.now)
                if result == "timed_out":
                    failure = dict(status="timed_out")
                else:
                    failure = dict(status="failed", reason=result)
                if attempt or result not in ("timed_out", "transient"):
                    return failure

    def save(self, db, game, kind, now):
        if kind == "schema":
            db.execute("INSERT OR REPLACE INTO schemas VALUES(?,?)", (game, now))
        else:
            value = "synthetic-library"
            if kind == "player":
                fetched, = db.execute("SELECT fetched FROM schemas WHERE game=?", (game,)).fetchone()
                evidence = assess(Schema(Status.COMPLETE, ("Lab",), ("Extra",), True, now - fetched),
                                  Player(Status.COMPLETE, (("Lab", True), ("Extra", False))))
                if evidence.status != Status.COMPLETE:
                    return dict(status="failed", reason=evidence.status.value)
                value = json.dumps(vars(evidence))
            db.execute("""INSERT INTO snapshots VALUES(?,?,1,?,?)
                ON CONFLICT(actor,game) DO UPDATE SET version=version+1,
                observed=excluded.observed,value=excluded.value""", (self.actor, game, now, value))
        return dict(status="success")
