from __future__ import annotations

from datetime import UTC, datetime
from pathlib import Path

import pytest

from nanomuse.tasks import TaskStore


def test_tasks_create_update_complete_reopen_and_delete(tmp_path: Path) -> None:
    store = TaskStore(tmp_path / "tasks.db")
    item = store.create("Book a dentist", description="Find a nearby clinic", priority="high")
    assert item.status == "open"
    assert item.priority == "high"
    assert item.source == "user"
    assert store.list("open") == [item]

    completed = store.update(item.id, status="done")
    assert completed is not None
    assert completed.status == "done"
    assert completed.completed_at
    assert store.list("open") == []
    assert store.list("done") == [completed]

    reopened = store.update(item.id, status="open", title="Book a dentist appointment")
    assert reopened is not None
    assert reopened.status == "open"
    assert reopened.completed_at == ""
    assert reopened.title == "Book a dentist appointment"
    assert reopened.updated_at >= item.updated_at

    assert store.delete(item.id)
    assert store.get(item.id) is None
    assert not store.delete(item.id)
    store.close()


def test_tasks_validate_title_priority_and_due_date(tmp_path: Path) -> None:
    store = TaskStore(tmp_path / "tasks.db")
    with pytest.raises(ValueError):
        store.create("   ")
    with pytest.raises(ValueError):
        store.create("A task", priority="urgent")
    with pytest.raises(ValueError):
        store.create("A task", due_at="next Tuesday")
    item = store.create("A task", due_at="2027-01-10T09:30:00+08:00")
    with pytest.raises(ValueError):
        store.update(item.id, priority="urgent")
    assert item.due_at == "2027-01-10T09:30:00+08:00"
    store.close()


def test_task_list_sorts_offset_timestamps_by_absolute_time(tmp_path: Path) -> None:
    store = TaskStore(tmp_path / "tasks.db")
    later_utc = store.create("Later", due_at="2027-01-01T03:00:00+00:00")
    earlier_utc = store.create("Earlier", due_at="2027-01-01T09:00:00+08:00")
    assert datetime.fromisoformat(earlier_utc.due_at).astimezone(UTC) < datetime.fromisoformat(
        later_utc.due_at
    ).astimezone(UTC)
    assert [item.id for item in store.list("open")] == [earlier_utc.id, later_utc.id]
    store.close()


def test_task_list_can_include_open_and_completed(tmp_path: Path) -> None:
    store = TaskStore(tmp_path / "tasks.db")
    first = store.create("First")
    second = store.create("Second")
    store.update(second.id, status="done")
    assert {item.id for item in store.list(None)} == {first.id, second.id}
    store.close()
