from __future__ import annotations

import asyncio
import sqlite3
from datetime import UTC, datetime, timedelta
from pathlib import Path
from zoneinfo import ZoneInfo

import pytest

from fastapi.testclient import TestClient

from nanomuse import prompts
from nanomuse.config import Settings
from nanomuse.goals import GoalStore
from nanomuse.llm import MockLLM
from nanomuse.server import create_app
from nanomuse.server.service import MuseService
from nanomuse.tools.goal_tools import Goals


def test_goal_check_in_persists_and_uses_iana_timezone(tmp_path: Path) -> None:
    store = GoalStore(tmp_path / "goals.db")
    goal = store.create(
        "Daily language practice",
        check_in="daily 08:00",
        timezone="Asia/Shanghai",
    )
    assert goal.timezone == "Asia/Shanghai"
    next_local = datetime.fromisoformat(goal.next_check_in).astimezone(ZoneInfo("Asia/Shanghai"))
    assert (next_local.hour, next_local.minute) == (8, 0)

    updated = store.update(goal.id, timezone="America/Los_Angeles")
    assert updated is not None
    assert updated.timezone == "America/Los_Angeles"
    next_local = datetime.fromisoformat(updated.next_check_in).astimezone(
        ZoneInfo("America/Los_Angeles")
    )
    assert (next_local.hour, next_local.minute) == (8, 0)
    store.close()


def test_goal_check_in_advances_in_saved_timezone_across_dst(tmp_path: Path) -> None:
    store = GoalStore(tmp_path / "goals.db")
    goal = store.create(
        "Daily walk",
        check_in="daily 08:00",
        timezone="America/Los_Angeles",
    )
    occurrence = "2027-03-06T16:00:00+00:00"  # 08:00 PST
    store._conn.execute(
        "UPDATE goals SET next_check_in = ? WHERE id = ?",
        (occurrence, goal.id),
    )
    store._conn.commit()

    fired_at = datetime(2027, 3, 6, 8, 0, 30, tzinfo=ZoneInfo("America/Los_Angeles"))
    advanced = store.mark_checked_in(
        goal.id,
        now=fired_at,
        occurrence=occurrence,
    )
    assert advanced is not None
    next_local = datetime.fromisoformat(advanced.next_check_in).astimezone(
        ZoneInfo("America/Los_Angeles")
    )
    assert (next_local.year, next_local.month, next_local.day, next_local.hour) == (
        2027, 3, 7, 8
    )
    assert next_local.utcoffset() == timedelta(hours=-7)
    store.close()


def test_goal_check_in_rejects_unknown_timezone(tmp_path: Path) -> None:
    store = GoalStore(tmp_path / "goals.db")
    with pytest.raises(ValueError, match="unknown IANA timezone"):
        store.create("Daily walk", check_in="daily 08:00", timezone="Mars/Olympus")
    store.close()


def test_goal_tool_refuses_to_schedule_check_in_without_known_timezone(tmp_path: Path) -> None:
    store = GoalStore(tmp_path / "goals.db")
    tool = Goals(store=store)
    result = asyncio.run(
        tool.execute(
            action="create",
            title="Daily reading",
            check_in="daily 08:00",
        )
    )
    assert not result.ok
    assert "timezone is unknown" in (result.error or "")
    assert store.list("active") == []
    store.close()


def test_goal_tool_inherits_timezone_when_updating_check_in_cadence(tmp_path: Path) -> None:
    store = GoalStore(tmp_path / "goals.db")
    goal = store.create("Read every day")
    tool = Goals(store=store)
    tool.timezone_of = lambda: "America/Los_Angeles"
    result = asyncio.run(
        tool.execute(
            action="update",
            goal_id=goal.id,
            check_in="weekdays 08:30",
        )
    )
    assert result.ok
    updated = store.get(goal.id)
    assert updated is not None
    assert updated.timezone == "America/Los_Angeles"
    assert "@ America/Los_Angeles" in result.output
    store.close()


def test_existing_goals_database_migrates_timezone_column(tmp_path: Path) -> None:
    path = tmp_path / "legacy-goals.db"
    conn = sqlite3.connect(path)
    conn.execute(
        """CREATE TABLE goals (
            id TEXT PRIMARY KEY, title TEXT NOT NULL, description TEXT NOT NULL DEFAULT '',
            status TEXT NOT NULL DEFAULT 'active', notes TEXT NOT NULL DEFAULT '',
            created_at TEXT NOT NULL, updated_at TEXT NOT NULL,
            category TEXT NOT NULL DEFAULT '', due TEXT NOT NULL DEFAULT '',
            check_in TEXT NOT NULL DEFAULT '', next_check_in TEXT NOT NULL DEFAULT '',
            proposal TEXT NOT NULL DEFAULT ''
        )"""
    )
    conn.commit()
    conn.close()

    store = GoalStore(path)
    columns = {row["name"] for row in store._conn.execute("PRAGMA table_info(goals)")}
    assert "timezone" in columns
    store.close()


def test_goal_tool_inherits_the_active_conversation_timezone(tmp_path: Path) -> None:
    store = GoalStore(tmp_path / "goals.db")
    tool = Goals(store=store)
    tool.timezone_of = lambda: "Asia/Shanghai"
    result = asyncio.run(
        tool.execute(
            action="create",
            title="Read every day",
            check_in="daily 08:00",
        )
    )
    assert result.ok
    goal = store.list("active")[0]
    assert goal.timezone == "Asia/Shanghai"
    assert "@ Asia/Shanghai" in result.output
    store.close()


def test_goal_api_accepts_and_updates_check_in_timezone(settings: Settings) -> None:
    settings.server.token = "goal-timezone-token"
    service = MuseService(settings, llm=MockLLM([]))
    app = create_app(settings, service)
    with TestClient(app) as client:
        client.headers["Authorization"] = "Bearer goal-timezone-token"
        legacy_goal = client.post("/api/goals", json={"title": "Legacy goal"}).json()
        missing_patch_timezone = client.patch(
            f"/api/goals/{legacy_goal['id']}",
            json={"check_in": "daily 08:00"},
        )
        assert missing_patch_timezone.status_code == 400

        missing_timezone = client.post(
            "/api/goals",
            json={"title": "No timezone", "check_in": "daily 08:00"},
        )
        assert missing_timezone.status_code == 400

        created = client.post(
            "/api/goals",
            json={
                "title": "Daily stretching",
                "check_in": "daily 08:00",
                "timezone": "Asia/Shanghai",
            },
        )
        assert created.status_code == 200
        goal = created.json()
        assert goal["timezone"] == "Asia/Shanghai"
        empty_timezone = client.patch(
            f"/api/goals/{goal['id']}",
            json={"check_in": "daily 09:00", "timezone": ""},
        )
        assert empty_timezone.status_code == 400

        updated = client.patch(
            f"/api/goals/{goal['id']}",
            json={"timezone": "America/Los_Angeles"},
        )
        assert updated.status_code == 200
        assert updated.json()["timezone"] == "America/Los_Angeles"
        invalid = client.patch(
            f"/api/goals/{goal['id']}",
            json={"timezone": "Mars/Olympus"},
        )
        assert invalid.status_code == 400


def test_goal_tool_cannot_remove_timezone_while_check_in_is_active(tmp_path: Path) -> None:
    store = GoalStore(tmp_path / "goals.db")
    goal = store.create(
        "Daily reading",
        check_in="daily 08:00",
        timezone="Asia/Shanghai",
    )
    tool = Goals(store=store)
    result = asyncio.run(
        tool.execute(
            action="update",
            goal_id=goal.id,
            timezone="",
        )
    )
    assert not result.ok
    assert store.get(goal.id).timezone == "Asia/Shanghai"
    store.close()


def test_goal_tool_and_system_prompt_require_explicit_user_timezone() -> None:
    assert "user's IANA timezone" in Goals.description
    assert "goal `check_in` cadence" in prompts.SYSTEM_PROMPT
    assert "Never silently substitute the server timezone" in prompts.SYSTEM_PROMPT
