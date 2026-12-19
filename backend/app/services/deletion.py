"""Synchronous account deletion and recovery from the same durable operation."""

import asyncio
import hashlib
import logging
import sys
from threading import Event, Thread

from app.auth_errors import AccountStateError
from app.persistence.database import Database
from app.persistence.deletion_monitor import DeletionMonitor, Poll
from app.persistence.deletion_repository import DeletionError, DeletionRepository, Lease
from app.services.auth import Clock

class _LocalOutput(logging.Handler):
    """Confirm a Page only after the entire local record has been flushed."""

    def emit(self, record: logging.LogRecord) -> None:
        try:
            stream = sys.stderr
            line = self.format(record) + "\n"
            if stream.write(line) != len(line):
                return
            stream.flush()
        except Exception:
            # Do not log sink errors recursively or expose raw exception data.
            return
        receipt = getattr(record, "deletion_receipt", None)
        if receipt is not None:
            receipt.set()


logger = logging.getLogger(__name__)
local_output = next((h for h in logger.handlers if h.name == "deletion_local"), None)
if local_output is None:
    local_output = _LocalOutput()
    local_output.name = "deletion_local"
    logger.addHandler(local_output)

# Keep INFO local when the application's inherited level excludes metrics.
metrics = logger.getChild("metrics")
metrics.setLevel(logging.INFO)
metrics.propagate = False
metrics.addHandler(local_output)

POLL_SECONDS = 30
RENEW_SECONDS = 60
HEARTBEAT_SECONDS = 120


def _alert(condition: str, *, page: bool) -> bool:
    receipt = Event()
    logger.log(
        logging.ERROR if page else logging.WARNING,
        "event=deletion_alert severity=%s condition=%s",
        "page" if page else "warning", condition,
        extra={"deletion_receipt": receipt},
    )
    return receipt.is_set()


def _report(poll: Poll) -> None:
    output = logger if logger.isEnabledFor(logging.INFO) else metrics
    output.info(
        "event=deletion_poll pending=%d oldest_ms=%d max_failures=%d "
        "claim_delay_ms=%d expired_ms=%d heartbeat_gap_ms=%d",
        poll.pending, poll.age_ms, poll.failures, poll.delay_ms,
        poll.expired_ms, poll.heartbeat_gap_ms,
    )
    if poll.inconsistent:
        logger.error("event=account_state_inconsistent")
    if poll.age_ms > 900_000:
        _alert("pending_age", page=poll.age_ms > 3_600_000)
    if poll.failures >= 3:
        _alert("cleanup_failures", page=poll.failures >= 5)
    if poll.delay_ms > 60_000:
        _alert("unclaimed", page=poll.delay_ms > 300_000)
    if poll.expired_ms > 60_000:
        _alert("lease_overdue", page=False)
    if poll.heartbeat_gap_ms > HEARTBEAT_SECONDS * 1000:
        _alert("heartbeat", page=True)


class DeletionService:
    def __init__(self, database: Database, clock: Clock):
        self.repository = DeletionRepository(database, clock)
        self.monitor = DeletionMonitor(database, clock)

    def delete(self, token: str) -> None:
        lease = self.repository.begin(hashlib.sha256(token.encode("utf-8")).digest())
        if lease is not None:
            self._complete(lease)

    def _renew(self, lease: Lease, stop: Event, lost: Event) -> None:
        while not stop.wait(RENEW_SECONDS):
            try:
                if self.repository.renew(lease):
                    continue
            except Exception:
                logger.error("event=deletion_renewal_failed")
            lost.set()
            return

    def _complete(self, lease: Lease) -> None:
        stop, lost = Event(), Event()
        renewer = Thread(target=self._renew, args=(lease, stop, lost))
        try:
            renewer.start()
            try:
                if lease.alert_pending:
                    # Emit before acknowledging. A crash may repeat the alert,
                    # never the accounting of the expired generation.
                    if not _alert("repeated_expiry", page=True):
                        raise DeletionError("deletion_incomplete")
                    if lost.is_set() or not self.repository.acknowledge_alert(lease):
                        raise DeletionError("deletion_incomplete")
                self.repository.finalize(lease, lost=lost.is_set)
                return
            finally:
                stop.set()
                renewer.join()
        except AccountStateError:
            raise
        except DeletionError as error:
            if error.code != "deletion_incomplete":
                raise
            logger.error("event=deletion_cleanup_failed")
        except Exception:
            # Alert delivery or acknowledgement failed. Keep the durable flag.
            logger.error("event=deletion_processing_failed")

        if not lost.is_set():
            try:
                self.repository.fail(lease, "cleanup_failed")
            except AccountStateError:
                raise
            except Exception:
                # The original lease remains reclaimable even without retry metadata.
                logger.error("event=deletion_retry_update_failed")
        raise DeletionError("deletion_incomplete")

    def recover(self) -> None:
        poll = self.monitor.poll()
        _report(poll)
        recovered, failed = False, poll.inconsistent
        for operation_id in poll.due:
            try:
                lease = self.repository.claim(operation_id)
                if lease is not None:
                    self._complete(lease)
                    recovered = True
            except AccountStateError:
                failed = True
                logger.error("event=account_state_inconsistent")
            except Exception:
                failed = True
                logger.error("event=deletion_recovery_failed")
        if poll.due or failed:
            self.monitor.record_result(recovered, failed)

    async def startup(self) -> None:
        self.last_poll = asyncio.get_running_loop().time()
        await self.scan()

    async def scan(self) -> None:
        try:
            await asyncio.to_thread(self.recover)
        except Exception:
            logger.error("event=deletion_poll_failed")
        else:
            self.last_poll = asyncio.get_running_loop().time()

    async def run(self, stop: asyncio.Event) -> None:
        while not stop.is_set():
            try:
                await asyncio.wait_for(stop.wait(), POLL_SECONDS)
            except TimeoutError:
                if not stop.is_set():
                    await self.scan()

    async def watchdog(self, stop: asyncio.Event) -> None:
        loop = asyncio.get_running_loop()
        while not stop.is_set():
            try:
                await asyncio.wait_for(stop.wait(), POLL_SECONDS)
            except TimeoutError:
                if loop.time() - self.last_poll > HEARTBEAT_SECONDS:
                    await asyncio.to_thread(_alert, "heartbeat", page=True)
