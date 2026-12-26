from __future__ import annotations

import asyncio
from pathlib import Path

from nanomuse import prompts
from nanomuse.schema import RiskLevel
from nanomuse.reminders import ReminderStore
from nanomuse.tasks import TaskStore
from nanomuse.tools.reminder_tools import Reminders
from nanomuse.tools.task_tools import Tasks


def test_tasks_tool_manages_standalone_checklist_items(tmp_path: Path) -> None:
    store = TaskStore(tmp_path / "tasks.db")
    changes: list[int] = []
    tool = Tasks(store=store, on_change=lambda: changes.append(1))

    missing = asyncio.run(tool.execute(action="create"))
    assert not missing.ok

    created = asyncio.run(
        tool.execute(action="create", title="Buy groceries", description="Milk and fruit")
    )
    assert created.ok
    item = store.list("open")[0]
    assert item.title == "Buy groceries"
    assert item.description == "Milk and fruit"
    assert item.source == "agent"

    listed = asyncio.run(tool.execute(action="list"))
    assert listed.ok and "Buy groceries" in listed.output

    edited = asyncio.run(tool.execute(action="update", task_id=item.id, title="Buy fruit"))
    assert edited.ok
    assert store.get(item.id).title == "Buy fruit"

    completed = asyncio.run(tool.execute(action="update", task_id=item.id, status="done"))
    assert completed.ok
    assert store.get(item.id).status == "done"

    reopened = asyncio.run(tool.execute(action="update", task_id=item.id, status="open"))
    assert reopened.ok
    assert store.get(item.id).status == "open"

    deleted = asyncio.run(tool.execute(action="delete", task_id=item.id))
    assert deleted.ok
    assert store.get(item.id) is None
    assert len(changes) == 5
    store.close()


def test_tasks_tool_assesses_mutations_and_keeps_list_safe(tmp_path: Path) -> None:
    store = TaskStore(tmp_path / "tasks.db")
    tool = Tasks(store=store)
    assert tool.assess({"action": "list"}).risk == RiskLevel.SAFE
    assert tool.assess({"action": "create", "title": "Buy milk"}).risk == RiskLevel.MODERATE
    assert (
        tool.assess({"action": "update", "task_id": "t_1", "status": "done"}).risk
        == RiskLevel.MODERATE
    )
    assert tool.assess({"action": "delete", "task_id": "t_1"}).risk == RiskLevel.MODERATE
    store.close()


def test_task_and_reminder_tools_describe_distinct_intents(tmp_path: Path) -> None:
    tasks = Tasks(store=TaskStore(tmp_path / "tasks.db"))
    reminders = Reminders(store=ReminderStore(tmp_path / "reminders.db"))

    assert "does not send a notification" in tasks.description
    assert "plain checklist item" in reminders.description
    assert "ask one concise question" in reminders.description
    assert "deadline" in tasks.description
    assert "周五前提交报告" in tasks.description
    assert "明天上午九点提醒我开会" in reminders.description
    assert "周五前提交报告" in prompts.SYSTEM_PROMPT
    assert "周五上午提醒我提交报告" in prompts.SYSTEM_PROMPT
    assert "runtime timezone is not proof" in reminders.description
    at_description = reminders.parameters["properties"]["at"]["description"]
    assert "supplied IANA timezone" in at_description
    assert "offset-bearing ISO-8601 timestamp" in at_description
    assert "Never silently substitute the server timezone" in prompts.SYSTEM_PROMPT
    assert "daylight-saving changes" in prompts.SYSTEM_PROMPT

    tasks.store.close()
    reminders.store.close()
