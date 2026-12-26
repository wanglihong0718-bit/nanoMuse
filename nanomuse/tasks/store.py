"""Standalone checklist tasks, separate from reminders and long-horizon goals."""

from __future__ import annotations

import sqlite3
import uuid
from dataclasses import dataclass
from datetime import UTC, datetime
from pathlib import Path

TASK_STATUSES = ("open", "done")
TASK_PRIORITIES = ("low", "normal", "high")


def _now() -> str:
    return datetime.now(UTC).isoformat(timespec="seconds")


def _due_sort_key(value: str) -> tuple[int, float, str]:
    """Sort ISO deadlines by their actual instant, not their textual UTC offset.

    Date-only and timezone-naive values have no offset; treat them as UTC solely
    for stable ordering. Keep the original value unchanged for client display.
    """
    if not value:
        return (1, 0.0, "")
    try:
        parsed = datetime.fromisoformat(value.replace("Z", "+00:00"))
    except ValueError:
        return (0, float("inf"), value)
    if parsed.tzinfo is None:
        parsed = parsed.replace(tzinfo=UTC)
    return (0, parsed.astimezone(UTC).timestamp(), value)


@dataclass
class Task:
    id: str
    title: str
    description: str
    status: str
    priority: str
    due_at: str
    source: str
    created_at: str
    updated_at: str
    completed_at: str

    def to_dict(self) -> dict[str, str | None]:
        return {
            "id": self.id,
            "title": self.title,
            "description": self.description,
            "status": self.status,
            "priority": self.priority,
            "due_at": self.due_at or None,
            "source": self.source,
            "created_at": self.created_at,
            "updated_at": self.updated_at,
            "completed_at": self.completed_at or None,
        }


class TaskStore:
    """Persistent user-owned checklist items; it never schedules or executes work."""

    def __init__(self, path: Path | str):
        self.path = str(path)
        self._conn = sqlite3.connect(self.path, check_same_thread=False)
        self._conn.row_factory = sqlite3.Row
        self._conn.executescript(
            """
            CREATE TABLE IF NOT EXISTS tasks (
                id TEXT PRIMARY KEY,
                title TEXT NOT NULL,
                description TEXT NOT NULL DEFAULT '',
                status TEXT NOT NULL DEFAULT 'open',
                priority TEXT NOT NULL DEFAULT 'normal',
                due_at TEXT NOT NULL DEFAULT '',
                source TEXT NOT NULL DEFAULT 'user',
                created_at TEXT NOT NULL,
                updated_at TEXT NOT NULL,
                completed_at TEXT NOT NULL DEFAULT ''
            );
            CREATE INDEX IF NOT EXISTS tasks_status_due ON tasks(status, due_at);
            """
        )
        self._conn.commit()

    def close(self) -> None:
        self._conn.close()

    def create(
        self, title: str, description: str = "", due_at: str = "",
        priority: str = "normal", source: str = "user",
    ) -> Task:
        title = title.strip()
        if not title:
            raise ValueError("task title is empty")
        if priority not in TASK_PRIORITIES:
            raise ValueError("priority must be low, normal or high")
        due_at = due_at.strip()
        if due_at:
            try:
                datetime.fromisoformat(due_at.replace("Z", "+00:00"))
            except ValueError as exc:
                raise ValueError("due_at must be an ISO-8601 date or timestamp") from exc
        now = _now()
        task_id = "t_" + uuid.uuid4().hex[:10]
        self._conn.execute(
            "INSERT INTO tasks (id,title,description,status,priority,due_at,source,"
            "created_at,updated_at,completed_at) VALUES (?,?,?,?,?,?,?,?,?,?)",
            (task_id, title, description.strip(), "open", priority, due_at, source or "user", now, now, ""),
        )
        self._conn.commit()
        return self.get(task_id)  # type: ignore[return-value]

    def get(self, task_id: str) -> Task | None:
        row = self._conn.execute("SELECT * FROM tasks WHERE id = ?", (task_id,)).fetchone()
        return self._row(row) if row else None

    def list(self, status: str | None = "open") -> list[Task]:
        if status is None:
            rows = self._conn.execute("SELECT * FROM tasks").fetchall()
        else:
            rows = self._conn.execute("SELECT * FROM tasks WHERE status=?", (status,)).fetchall()
        rows = sorted(
            rows,
            key=lambda row: (
                0 if row["status"] == "open" else 1,
                *_due_sort_key(row["due_at"]),
                # Newer tasks first when deadlines are equal.
                -datetime.fromisoformat(row["created_at"].replace("Z", "+00:00")).timestamp(),
            ),
        )
        return [self._row(row) for row in rows]

    def update(self, task_id: str, **changes: str | None) -> Task | None:
        item = self.get(task_id)
        if item is None:
            return None
        allowed = {"title", "description", "due_at", "priority", "status"}
        if not changes or set(changes) - allowed:
            raise ValueError("no valid task fields supplied")
        values: dict[str, str] = {}
        for key, value in changes.items():
            if value is None:
                continue
            if key == "title":
                value = value.strip()
                if not value:
                    raise ValueError("task title is empty")
            if key == "priority" and value not in TASK_PRIORITIES:
                raise ValueError("priority must be low, normal or high")
            if key == "status" and value not in TASK_STATUSES:
                raise ValueError("status must be open or done")
            if key == "due_at":
                value = value.strip()
                if value:
                    try:
                        datetime.fromisoformat(value.replace("Z", "+00:00"))
                    except ValueError as exc:
                        raise ValueError("due_at must be an ISO-8601 date or timestamp") from exc
            values[key] = value
        if not values:
            raise ValueError("no task fields supplied")
        values["updated_at"] = _now()
        if values.get("status") == "done":
            values["completed_at"] = values["updated_at"]
        elif values.get("status") == "open":
            values["completed_at"] = ""
        assignments = ", ".join(f"{key}=?" for key in values)
        self._conn.execute(
            f"UPDATE tasks SET {assignments} WHERE id=?",
            (*values.values(), task_id),
        )
        self._conn.commit()
        return self.get(task_id)

    def delete(self, task_id: str) -> bool:
        cur = self._conn.execute("DELETE FROM tasks WHERE id=?", (task_id,))
        self._conn.commit()
        return cur.rowcount > 0

    @staticmethod
    def _row(row: sqlite3.Row) -> Task:
        return Task(
            id=row["id"], title=row["title"], description=row["description"],
            status=row["status"], priority=row["priority"], due_at=row["due_at"],
            source=row["source"], created_at=row["created_at"],
            updated_at=row["updated_at"], completed_at=row["completed_at"],
        )
