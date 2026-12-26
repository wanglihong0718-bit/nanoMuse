from __future__ import annotations

import asyncio
import sqlite3
from datetime import UTC, datetime, timedelta
from pathlib import Path
from zoneinfo import ZoneInfo

import pytest

from nanomuse.goals.store import next_check_in
from nanomuse.reminders import ReminderStore, parse_when
from nanomuse.schema import RiskLevel
from nanomuse.tools import Reminders


def test_parse_when_reads_what_the_model_writes():
    tz = datetime.now().astimezone().tzinfo
    assert parse_when("2026-09-23 18:00") == datetime(2026, 9, 23, 18, 0, tzinfo=tz)
    assert parse_when("2026-09-23T18:00") == datetime(2026, 9, 23, 18, 0, tzinfo=tz)
    assert parse_when("2026-09-23 18:00:30") == datetime(2026, 9, 23, 18, 0, 30, tzinfo=tz)
    # an explicit offset is kept
    assert parse_when("2026-09-23T18:00:00+02:00").utcoffset() == timedelta(hours=2)
    shanghai = parse_when("2026-09-23 18:00", "Asia/Shanghai")
    assert shanghai == datetime(2026, 9, 23, 18, 0, tzinfo=ZoneInfo("Asia/Shanghai"))
    assert parse_when("tomorrow at six") is None
    assert parse_when("") is None


def test_reminders_fire_once_and_routines_repeat(tmp_path: Path):
    store = ReminderStore(tmp_path / "r.db")
    with pytest.raises(ValueError):
        store.create("call mum", at="yesterday")
    with pytest.raises(ValueError):
        store.create("call mum", at="2020-01-01 10:00")  # in the past
    with pytest.raises(ValueError):
        store.create("standup", repeat="every other tuesday")
    with pytest.raises(ValueError):
        store.create("   ", at="2999-01-01 10:00")

    soon = (datetime.now().astimezone() + timedelta(minutes=5)).strftime("%Y-%m-%d %H:%M")
    once = store.create("call mum", at=soon, thread="t_1")
    assert once.kind == "remind" and once.status == "active" and not once.repeating
    assert once.thread == "t_1"
    assert datetime.fromisoformat(once.next_at) > datetime.now(UTC)
    assert store.due() == []
    later = datetime.now(UTC) + timedelta(minutes=10)
    assert [r.id for r in store.due(later)] == [once.id]
    fired = store.mark_fired(once.id, later)
    assert fired.status == "done" and fired.next_at == "" and fired.fired == 1
    assert store.due(later + timedelta(days=1)) == []
    # a finished one-off shows in the full list, not the active one
    assert store.list("active") == []
    assert [r.id for r in store.list(None)] == [once.id]
    assert store.mark_fired(once.id) is None  # already done

    routine = store.create("summarise unread email", repeat="daily 08:00", kind="task")
    assert routine.repeating and routine.kind == "task"
    first = datetime.fromisoformat(routine.next_at)
    fired = store.mark_fired(routine.id, first + timedelta(seconds=30), occurrence=routine.next_at)
    assert fired.status == "active" and fired.fired == 1
    assert datetime.fromisoformat(fired.next_at) - first == timedelta(days=1)
    # A crash after the source update but before the outbox acknowledgement replays this
    # call. The occurrence key keeps the cadence and count from advancing a second time.
    replayed = store.mark_fired(
        routine.id, first + timedelta(seconds=30), occurrence=routine.next_at
    )
    assert replayed.next_at == fired.next_at and replayed.fired == 1
    # "at" is ignored for routines: the cadence decides
    weekly = store.create("weekly review", at="2020-01-01 10:00", repeat="weekly mon 09:00")
    assert datetime.fromisoformat(weekly.next_at).astimezone().weekday() == 0

    # cancel: only active items, and never twice
    cancelled = store.cancel(routine.id)
    assert cancelled.status == "cancelled" and cancelled.next_at == ""
    assert store.cancel(routine.id) is None
    assert store.cancel("r_nope") is None
    assert [r.id for r in store.list("active")] == [weekly.id]
    assert store.delete(weekly.id) and store.get(weekly.id) is None
    assert store.list("active") == []
    assert once.render().startswith(f"[{once.id}] ") and "call mum" in once.render()
    store.close()


def test_reminder_store_adds_timezone_column_to_existing_database(tmp_path: Path):
    path = tmp_path / "legacy.db"
    conn = sqlite3.connect(path)
    conn.execute(
        """CREATE TABLE reminders (
            id TEXT PRIMARY KEY, text TEXT NOT NULL, kind TEXT NOT NULL DEFAULT 'remind',
            thread TEXT NOT NULL DEFAULT 'main', status TEXT NOT NULL DEFAULT 'active',
            next_at TEXT NOT NULL DEFAULT '', repeat TEXT NOT NULL DEFAULT '',
            created_at TEXT NOT NULL, last_fired_at TEXT NOT NULL DEFAULT '',
            fired INTEGER NOT NULL DEFAULT 0
        )"""
    )
    conn.commit()
    conn.close()

    store = ReminderStore(path)
    columns = {row["name"] for row in store._conn.execute("PRAGMA table_info(reminders)")}
    assert "timezone" in columns
    store.close()


def test_recurring_reminder_keeps_user_wall_clock_time_across_dst(tmp_path: Path):
    store = ReminderStore(tmp_path / "timezone.db")
    zone = ZoneInfo("America/New_York")
    item = store.create("daily briefing", repeat="daily 08:00", timezone="America/New_York")
    assert item.timezone == "America/New_York"
    assert datetime.fromisoformat(item.next_at).astimezone(zone).hour == 8

    # Simulate the spring-forward occurrence: the next run must still be 08:00 locally,
    # even though the UTC offset changes from -05:00 to -04:00.
    occurrence = datetime(2027, 3, 7, 8, 0, tzinfo=zone).astimezone(UTC).isoformat(
        timespec="seconds"
    )
    store._conn.execute("UPDATE reminders SET next_at = ? WHERE id = ?", (occurrence, item.id))
    store._conn.commit()
    fired = store.mark_fired(
        item.id,
        datetime(2027, 3, 7, 8, 0, 30, tzinfo=zone).astimezone(UTC),
        occurrence=occurrence,
    )
    assert fired is not None
    next_local = datetime.fromisoformat(fired.next_at).astimezone(zone)
    assert (next_local.year, next_local.month, next_local.day, next_local.hour) == (2027, 3, 8, 8)
    assert next_local.utcoffset() == timedelta(hours=-4)

    with pytest.raises(ValueError, match="unknown IANA timezone"):
        store.create("bad zone", repeat="daily 08:00", timezone="Mars/Olympus")
    store.close()


def test_recurring_wall_time_normalizes_nonexistent_dst_time_forward():
    zone = ZoneInfo("America/New_York")
    # 02:30 does not exist on the 2027 spring-forward date. The policy is to
    # move it forward by the DST gap to 03:30 local time.
    after = datetime(2027, 3, 14, 0, 0, tzinfo=zone)
    next_run = next_check_in("daily 02:30", after=after)
    assert next_run is not None
    assert (next_run.year, next_run.month, next_run.day, next_run.hour, next_run.minute) == (
        2027, 3, 14, 3, 30
    )
    assert next_run.utcoffset() == timedelta(hours=-4)


def test_recurring_wall_time_uses_first_occurrence_on_dst_fallback():
    zone = ZoneInfo("America/New_York")
    # 01:30 occurs twice on the 2027 fall-back date. Use the first occurrence
    # (fold=0), avoiding an accidental duplicate run in the repeated hour.
    after = datetime(2027, 11, 7, 0, 0, tzinfo=zone)
    next_run = next_check_in("daily 01:30", after=after)
    assert next_run is not None
    assert (next_run.year, next_run.month, next_run.day, next_run.hour, next_run.minute) == (
        2027, 11, 7, 1, 30
    )
    assert next_run.fold == 0
    assert next_run.utcoffset() == timedelta(hours=-4)


def test_recurring_wall_time_does_not_reschedule_past_time_during_second_dst_hour():
    zone = ZoneInfo("America/New_York")
    # The second 01:00 is after the first 01:30 in absolute time. Since the
    # schedule policy uses the first 01:30, the next run must be tomorrow.
    after = datetime(2027, 11, 7, 1, 0, tzinfo=zone, fold=1)
    next_run = next_check_in("daily 01:30", after=after)
    assert next_run is not None
    assert (next_run.year, next_run.month, next_run.day, next_run.hour, next_run.minute) == (
        2027, 11, 8, 1, 30
    )


def test_reminders_tool(tmp_path: Path):
    store = ReminderStore(tmp_path / "r.db")
    changes: list[int] = []
    tool = Reminders(store=store)
    tool.thread_of = lambda: "t_9"
    tool.on_change = lambda: changes.append(1)

    run = asyncio.run
    r = run(tool.execute(action="create", text="call mum"))
    assert not r.ok and "at" in (r.error or "")
    r = run(tool.execute(action="create", text="call mum", at="not a time"))
    assert not r.ok and "could not read" in (r.error or "")

    soon = (datetime.now().astimezone() + timedelta(hours=1)).strftime("%Y-%m-%d %H:%M")
    r = run(tool.execute(action="create", text="call mum", at=soon))
    assert r.ok and r.output.startswith("Reminder set.") and changes == [1]
    item = store.list("active")[0]
    assert item.thread == "t_9" and item.kind == "remind"

    r = run(
        tool.execute(
            action="create",
            text="check the weather",
            repeat="daily 07:00",
            kind="task",
            timezone="Asia/Shanghai",
        )
    )
    assert r.ok and r.output.startswith("Routine set.")
    assert any(item.timezone == "Asia/Shanghai" for item in store.list("active"))
    r = run(tool.execute(action="list"))
    assert "call mum" in r.output and "daily 07:00" in r.output
    r = run(tool.execute(action="cancel", reminder_id=item.id))
    assert r.ok and r.output.startswith("Cancelled.") and len(changes) == 3
    r = run(tool.execute(action="cancel", reminder_id=item.id))
    assert not r.ok
    create = tool.assess({"action": "create", "text": "call mum", "at": soon})
    assert create.summary.startswith(f"reminders create: {soon}")
    # creating standing work is a change of state; listing and cancelling are not
    assert create.risk == RiskLevel.MODERATE
    assert tool.assess({"action": "list"}).risk == RiskLevel.SAFE
    assert tool.assess({"action": "cancel", "reminder_id": "r_x"}).risk == RiskLevel.MODERATE
    store.close()
