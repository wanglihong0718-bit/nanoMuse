"""Reminders and routines (create / list / cancel)."""

from __future__ import annotations

from collections.abc import Callable
from typing import Any

from nanomuse.reminders import ReminderStore
from nanomuse.schema import RiskLevel, ToolResult
from nanomuse.tools.base import BaseTool, CallAssessment


class Reminders(BaseTool):
    name: str = "reminders"
    description: str = (
        "Schedule a time-based notification or an action the user explicitly asked to run later. "
        "Use kind='remind' when the agent should simply tell the user something at that time "
        "('remind me at six to call mum'); use kind='task' only when the agent should perform "
        "the requested work then and report the result ('check tomorrow's weather at 8'). "
        "Use this for 'remind me', 'notify me', 'tell me at 9', 'every weekday morning', "
        "or an explicit request to do something at a scheduled time "
        "(Chinese examples: '明天上午九点提醒我开会', "
        "'每天早上八点提醒我吃药', '明天八点帮我查天气'). Do NOT use it for a plain "
        "checklist item or a deadline such as 'submit the report by Friday' unless the user "
        "also asks for a notification or scheduled action; use the tasks tool for that. "
        "Actions: create (text, kind, and either at='YYYY-MM-DDTHH:MM:SS+08:00' with an explicit "
        "UTC offset for a one-off, or repeat='daily 08:00' | 'weekdays 07:30' | 'weekly mon 09:00' | "
        "'monthly 1 09:00' for a routine), list, cancel (reminder_id). Resolve relative times "
        "from the current date/time and timezone supplied in context. Prefer an offset-bearing "
        "ISO timestamp for one-off reminders when the user's timezone is known. When the "
        "User timezone context is present, use that IANA timezone and local time. If it is absent, "
        "the runtime timezone is not proof of the user's device timezone. "
        "For recurring schedules, pass timezone as an IANA name such as 'Asia/Shanghai' or "
        "'America/Los_Angeles'; it is stored with the reminder and DST is handled in that zone. "
        "Never assume the server timezone is the user's timezone. If the user's timezone is not "
        "known, ask which timezone to use before creating a recurring reminder. One-off reminders "
        "should use an explicit UTC offset when known. If the time, date, or timezone cannot be "
        "determined confidently, ask one concise question instead of guessing. 'Tomorrow morning' "
        "may use 09:00 only when the user's wording permits that reasonable default; preserve an "
        "exact time whenever one is stated. "
        "Scheduled reminders and routines are fired by the server scheduler, whether or not "
        "the app is open, and appear in Upcoming."
    )
    parameters: dict[str, Any] = {
        "type": "object",
        "properties": {
            "action": {"type": "string", "enum": ["create", "list", "cancel"]},
            "text": {
                "type": "string",
                "description": "What to remind about, or what to do, in the user's words.",
            },
            "kind": {"type": "string", "enum": ["remind", "task"]},
            "at": {
                "type": "string",
                "description": ("One-off local date/time: 'YYYY-MM-DD HH:MM' interpreted in the supplied IANA timezone; "
                "an offset-bearing ISO-8601 timestamp (for example '2026-12-27T09:00:00+08:00') "
                "is an absolute instant and is preferred when the user's offset is known."),
            },
            "repeat": {
                "type": "string",
                "description": (
                    "Routine: 'daily 08:00', 'weekdays 07:30', 'weekly mon 09:00', "
                    "'monthly 1 09:00' (local time)."
                ),
            },
            "timezone": {
                "type": "string",
                "description": "IANA timezone for the schedule, e.g. Asia/Shanghai or America/Los_Angeles.",
            },
            "reminder_id": {"type": "string"},
        },
        "required": ["action"],
    }
    risk: RiskLevel = RiskLevel.SAFE
    store: ReminderStore
    thread_of: Callable[[], str] = lambda: "main"
    timezone_of: Callable[[], str] = lambda: ""
    on_change: Callable[[], None] | None = None

    def assess(self, args: dict[str, Any]) -> CallAssessment:
        a = super().assess(args)
        action = str(args.get("action") or "?")
        if action == "create":
            a.risk = RiskLevel.MODERATE
            when = args.get("repeat") or args.get("at") or "?"
            detail = f"{when}: {str(args.get('text') or '')[:60]}"
        elif action == "cancel":
            a.risk = RiskLevel.MODERATE
            detail = str(args.get("reminder_id") or "")
        else:
            detail = ""
        a.summary = f"reminders {action}" + (f": {detail}" if detail else "")
        return a

    async def execute(
        self,
        action: str = "",
        text: str | None = None,
        kind: str | None = None,
        at: str | None = None,
        repeat: str | None = None,
        timezone: str | None = None,
        reminder_id: str | None = None,
        **_: Any,
    ) -> ToolResult:
        try:
            if action == "create":
                if not text:
                    return ToolResult.fail("`text` is required")
                if not (at or repeat):
                    return ToolResult.fail("give `at` (one-off) or `repeat` (routine)")
                item = self.store.create(
                    text,
                    at=at or "",
                    repeat=repeat or "",
                    kind=kind or "remind",
                    thread=self.thread_of(),
                    timezone=timezone or self.timezone_of() or "",
                )
                self._changed()
                verb = "Routine set" if item.repeating else "Reminder set"
                return ToolResult(output=f"{verb}.\n{item.render()}")
            if action == "list":
                items = self.store.list("active")
                if not items:
                    return ToolResult(output="Nothing scheduled.")
                return ToolResult(output="\n".join(i.render() for i in items))
            if action == "cancel":
                if not reminder_id:
                    return ToolResult.fail("`reminder_id` is required")
                cancelled = self.store.cancel(reminder_id)
                if cancelled is None:
                    return ToolResult.fail(f"no active reminder {reminder_id}")
                self._changed()
                return ToolResult(output=f"Cancelled.\n{cancelled.render()}")
            return ToolResult.fail(f"unknown action {action!r}")
        except ValueError as exc:
            return ToolResult.fail(str(exc))

    def _changed(self) -> None:
        if self.on_change is not None:
            self.on_change()
