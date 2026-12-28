"""Standalone checklist tasks (create / list / update / delete)."""

from __future__ import annotations

from collections.abc import Callable
from typing import Any

from nanomuse.schema import RiskLevel, ToolResult
from nanomuse.tasks import TaskStore
from nanomuse.tools.base import BaseTool, CallAssessment


class Tasks(BaseTool):
    name: str = "tasks"
    description: str = (
        "Manage the user's standalone checklist tasks: things they intend to finish, "
        "not things they asked the agent to notify them about or execute at a scheduled time. "
        "Use this for 'add buy milk to my list', 'I need to submit the report', or "
        "'finish the slides by Friday' (Chinese examples: '把买牛奶加入待办', '周五前提交报告'). "
        "An optional due_at is only a deadline shown on the task; "
        "it does not send a notification, wake the agent, or schedule work. "
        "If the user says 'remind me', 'notify me', 'tell me at 9', or asks for work to run "
        "at a particular time, use the reminders tool instead. "
        "Actions: create (title, optional description, due_at ISO date/time, priority "
        "low/normal/high), list, update (task_id and any of "
        "title/description/due_at/priority/status), "
        "delete (task_id). Use status='done' only when the user says the task is completed; "
        "use status='open' to reopen. Never turn a plain deadline into a reminder without a "
        "notification or scheduled-action request."
    )
    parameters: dict[str, Any] = {
        "type": "object",
        "properties": {
            "action": {"type": "string", "enum": ["create", "list", "update", "delete"]},
            "task_id": {"type": "string"},
            "title": {"type": "string"},
            "description": {"type": "string"},
            "due_at": {
                "type": "string",
                "description": "Optional ISO-8601 deadline; does not trigger a notification.",
            },
            "priority": {"type": "string", "enum": ["low", "normal", "high"]},
            "status": {"type": "string", "enum": ["open", "done"]},
        },
        "required": ["action"],
    }
    risk: RiskLevel = RiskLevel.SAFE
    store: TaskStore
    on_change: Callable[[], None] | None = None

    def assess(self, args: dict[str, Any]) -> CallAssessment:
        assessment = super().assess(args)
        action = str(args.get("action") or "?")
        if action in {"create", "update", "delete"}:
            assessment.risk = RiskLevel.MODERATE
        detail = str(args.get("title") or args.get("task_id") or "")[:80]
        assessment.summary = f"tasks {action}" + (f": {detail}" if detail else "")
        return assessment

    async def execute(
        self,
        action: str = "",
        task_id: str | None = None,
        title: str | None = None,
        description: str | None = None,
        due_at: str | None = None,
        priority: str | None = None,
        status: str | None = None,
        **_: Any,
    ) -> ToolResult:
        try:
            if action == "create":
                if not title:
                    return ToolResult.fail("`title` is required")
                item = self.store.create(
                    title,
                    description=description or "",
                    due_at=due_at or "",
                    priority=priority or "normal",
                    source="agent",
                )
                self._changed()
                return ToolResult(output=f"Task created.\n{item.title} [{item.id}]")
            if action == "list":
                items = self.store.list(None)
                if not items:
                    return ToolResult(output="No tasks.")
                return ToolResult(
                    output="\n".join(
                        f"[{item.status}] {item.title} ({item.priority}) [{item.id}]"
                        + (f" — {item.description}" if item.description else "")
                        for item in items
                    )
                )
            if action == "update":
                if not task_id:
                    return ToolResult.fail("`task_id` is required")
                changes = {
                    key: value for key, value in {
                        "title": title,
                        "description": description,
                        "due_at": due_at,
                        "priority": priority,
                        "status": status,
                    }.items() if value is not None
                }
                if not changes:
                    return ToolResult.fail("provide at least one field to update")
                item = self.store.update(task_id, **changes)
                if item is None:
                    return ToolResult.fail(f"no task {task_id}")
                self._changed()
                return ToolResult(output=f"Task updated.\n{item.title} [{item.status}]")
            if action == "delete":
                if not task_id:
                    return ToolResult.fail("`task_id` is required")
                if not self.store.delete(task_id):
                    return ToolResult.fail(f"no task {task_id}")
                self._changed()
                return ToolResult(output=f"Task deleted: {task_id}")
            return ToolResult.fail(f"unknown action {action!r}")
        except ValueError as exc:
            return ToolResult.fail(str(exc))

    def _changed(self) -> None:
        if self.on_change is not None:
            self.on_change()
