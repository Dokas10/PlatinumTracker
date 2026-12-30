"""D87–D91. Online synthetic membership only. No sync or completion evidence."""
from app.persistence.tracking_repository import TrackingConflict, TrackingList, TrackingRepository


class TrackingService:
    def __init__(self, repository: TrackingRepository):
        self.repository = repository

    def put(self, token: str, version: str, app_id: int, state: str | None = None,
            *, pause_app_id: int | None = None) -> TrackingList:
        with self.repository.edit(token, version) as (tx, current):
            states = {item.app_id: item.state for item in current.items}
            old = states.get(app_id)
            desired = state if state is not None else old or "active"
            if pause_app_id is not None and (desired != "active" or old == "active"):
                raise TrackingConflict("invalid_pause_choice")
            if desired == old:
                return current
            if desired == "archived" and old in ("active", "paused"):
                raise TrackingConflict("completion_required")
            if desired == "active":
                tx.require_eligible(app_id)
                count = sum(value == "active" for value in states.values())
                if pause_app_id is not None:
                    if count != 5 or states.get(pause_app_id) != "active":
                        raise TrackingConflict("invalid_pause_choice")
                    tx.set_state(pause_app_id, "paused")
                elif count >= 5:
                    raise TrackingConflict("active_limit_reached")
            elif desired != "paused" or old != "active":
                raise TrackingConflict("invalid_transition")

            tx.advance()
            if old is None:
                tx.add(app_id, len(states), self.repository.library.clock())
            else:
                tx.set_state(app_id, desired)
            return tx.read()

    def remove(self, token: str, version: str, app_id: int) -> TrackingList:
        with self.repository.edit(token, version) as (tx, current):
            remaining = tuple(item.app_id for item in current.items if item.app_id != app_id)
            if len(remaining) == len(current.items):
                return current
            tx.remove(app_id)
            tx.order(remaining)
            tx.advance()
            return tx.read()

    def reorder(self, token: str, version: str, ids: tuple[int, ...]) -> TrackingList:
        with self.repository.edit(token, version) as (tx, current):
            previous = tuple(item.app_id for item in current.items)
            if len(ids) != len(previous) or set(ids) != set(previous):
                raise TrackingConflict("invalid_order")
            if ids == previous:
                return current
            tx.order(ids)
            tx.advance()
            return tx.read()
