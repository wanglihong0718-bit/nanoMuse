# Personal Agent — Today & Tasks Contract

Status: Android, iOS and Web Today plus standalone Tasks surfaces are implemented in source. Build, typecheck and test verification is still pending.
Last reviewed: 2026-12-26.

## Product intent

Today is the user's daily action center. It answers three questions:

1. What is happening today?
2. What needs my attention next?
3. What have I asked Personal Agent to remind me about or do?

Today is a distinct destination. **Feed is an activity/content stream, not Today.**
**Goals remain long-horizon outcomes and are not renamed Tasks.**

## Data ownership (reuse before creating)

The first implementation must aggregate existing sources rather than introduce a second scheduler or duplicate store.

| Source | Existing owner | Use in Today | Mutability |
|---|---|---|---|
| Calendar events | calendar connector / `/api/calendar` | Today's and upcoming events | Read-only in Personal Agent |
| One-off reminders | `ReminderStore` / `/api/reminders` | Time-based things the user asked to be reminded about | Existing create, fire, cancel |
| Repeating routines | `ReminderStore` / `/api/reminders` (`repeat` set) | Recurring agent work or reminders | Existing create, fire, cancel |
| Goal next steps | `GoalStore` / `/api/upcoming` | Next action for an active long-term goal | Managed by Goals |
| Goal check-ins | `GoalStore` / `/api/upcoming` | Scheduled progress check-ins | Managed by Goals |

Goal check-in cadence now stores an optional IANA timezone on each goal. New agent-created goals inherit the active conversation's client timezone; REST clients must pass `timezone` when creating or changing a cadence. The API rejects a new cadence without a known timezone rather than silently using the server timezone. The scheduler stores the next occurrence in UTC but calculates the cadence in the saved local timezone, including DST transitions. Legacy goals without a timezone retain server-local scheduling until the cadence or timezone is updated. Web, Android and iOS Today views display the check-in in its saved timezone.
| Agent follow-ups | `MuseService` / `/api/upcoming` | Questions or decisions waiting for the user | Managed by existing follow-up flow |
| Event/mail/device triggers | trigger store / `/api/upcoming` | Contextual upcoming triggers | Managed by existing trigger flow |

Do not copy these records into a new Today database. Keep their source IDs so actions route back to the owning API.

## Existing server contract

All endpoints below require `Authorization: Bearer <server token>`.

- `GET /api/calendar?days=2`: calendar view; optionally `refresh=1`.
- `GET /api/reminders`: active reminders and routines, ordered by next occurrence.
- `GET /api/reminders?all=1`: active and recently finished reminders.
- `POST /api/reminders`: create with `{text, at, repeat, kind, thread}`; one-off uses `at`, repeating uses `repeat`.
- `POST /api/reminders/{id}/fire`: deliver the reminder/routine to the agent now; this is **not** a user-completed checkbox.
- `DELETE /api/reminders/{id}`: cancel an active reminder/routine.
- `GET /api/upcoming`: goal queue, check-ins, reminders, triggers, follow-ups, quiet hours and next scheduler wake.

The `Reminder` record has `id`, `text`, `kind`, `thread`, `status`, `next_at`, `repeat`, `timezone`, `created_at`, `last_fired_at`, and `fired`. The `timezone` is an optional IANA zone for local-time scheduling; legacy records without one retain server-local behavior. Its kinds are `remind` and `task`; the latter is the existing agent-executed scheduled-work path, not a general-purpose checklist task.

## First UI release

### Today overview

- Date header and refresh action.
- Standalone checklist tasks with create, complete and reopen actions.
- Agenda grouped into Today / Later, with local-time display.
- Calendar events shown as read-only context.
- Reminder and routine cards show next time, repeat cadence and active/done state.
- Goal queue and check-ins shown as compact links into Goals.
- Follow-ups shown as pending attention, not mixed into calendar events.
- Empty, loading, disconnected, invalid-token and partial-source states.
- If the app server is not paired, explain that Today needs a paired Personal Agent server and link to the existing pairing settings. Do not silently display an empty agenda.

### Actions

- Open an item in its owning feature or chat.
- Fire a reminder/routine only after explicit user action.
- Cancel only after confirmation.
- Create a reminder/routine through the existing chat flow in the first release; Today provides a shortcut that opens Chat with a reminder prompt prefilled.
- Do not show a generic “mark task complete” control for reminders: the current fire endpoint hands work to the agent and is not equivalent to completion.

### Explicitly deferred

- Task due-date notifications and task-specific reminders; standalone checklist status is user-managed and does not schedule work.
- Two-way calendar event editing.
- Cross-source automatic task extraction.
- Autonomous actions without a user-visible trigger, approval boundary or audit trail.

## Implementation status (2026-12-26)\n\n- Android: added a Today tab, authenticated app-server client, calendar/reminder/goal/check-in/follow-up aggregation (including waiting replies), partial calendar-feed error display, refresh, explicit fire/cancel actions, a prefilled Chat reminder shortcut, unpaired connection state, and English/Simplified Chinese labels. JVM client tests were added.\n- iOS: added a Today tab, authenticated app-server client using the existing Keychain pairing, the same read aggregation (including waiting replies and partial calendar-feed errors) and explicit fire/cancel actions, a prefilled Chat reminder shortcut, pairing navigation, and a decoder test.\n- Web: added a Today destination and overview screen using the existing same-origin API client; it requests one calendar day, displays partial calendar-feed errors, reuses the upcoming/reminder endpoints, and provides a prefilled Chat reminder shortcut.\n- Static checks so far: Android English/Chinese resource keys have no duplicates and Today UI references resolve.\n- Not verified: Android Gradle build/unit/instrumentation tests, iOS Xcode build/XCTest/simulator/device behavior, and Web typecheck/tests.\n\n## Native and Web integration rules

- Phone App is the primary experience; Web is a companion.
- Android and iOS must use the paired Python app-server URL and bearer token, not the Cloud relay URL/provider key.
- Reuse the existing secure pairing store/Keychain and authenticated API conventions.
- Keep network I/O off the UI thread; never log or display the bearer token.
- Do not add a second reminder scheduler or local-only shadow copy.
- Preserve source identity and route actions to the source API.
- Use explicit refresh and a clear offline state; do not claim background sync unless implemented and tested.

## Acceptance criteria

1. A paired client can load Today without exposing credentials.
2. Calendar, reminders/routines, goals/check-ins and follow-ups remain distinguishable.
3. Times are displayed in the device's local timezone; server ISO timestamps are parsed with offsets.
4. Refresh and source failures do not crash the screen; partial data is labelled.
5. Fire/cancel actions call only their existing source endpoints and update the view after success.
6. An unpaired client offers the existing server-pairing route instead of a misleading blank state.
7. Tests cover parsing, auth headers, error mapping, refresh, fire and cancel.
8. Android, iOS and Web changes are build/typecheck/test verified before the feature is called complete.

## Follow-up correction (2026-12-26)

- iOS Today time labels now parse ISO-8601 timestamps and format them in the device's current time zone instead of slicing the server timestamp string. Date-only values remain unchanged.
- Added XCTest coverage for UTC and America/Los_Angeles conversion plus date-only values. The XCTest has been added but has not yet been executed; the iOS build remains unverified.

## Standalone Tasks contract (2026-12-26)

Independent checklist tasks are now a separate server-owned data type. They are not reminders/routines and are not Goal steps.

- SQLite owner: `tasks.db`, shared by all paired clients.
- Fields: `id`, `title`, `description`, `status` (`open` / `done`), `priority` (`low` / `normal` / `high`), `due_at` (optional ISO-8601 date/timestamp), `source`, `created_at`, `updated_at`, `completed_at`.
- Task lists sort open items before completed items, then by the absolute instant represented by an ISO timestamp (so different UTC offsets do not produce misleading order); date-only values remain date-only in storage and display.
- `GET /api/tasks`: open tasks; `?all=1` includes completed tasks.
- `POST /api/tasks`: create a user task.
- `PATCH /api/tasks/{id}`: edit fields or change status. Reopening clears `completed_at`.
- `DELETE /api/tasks/{id}`: permanently delete after explicit user action.
- All routes require the paired server bearer token and publish a `tasks` change event.
- The agent also has a `tasks` tool for natural-language create/list/update/delete. Mutations are moderate-risk actions; list is safe. Agent-created records use `source=agent`.
- Natural-language boundary: plain to-dos and deadlines (for example, “submit the report by Friday”) use `tasks`; `due_at` is a displayed deadline only and never schedules a notification. Explicit “remind me / notify me” requests use the existing `reminders` tool with `kind=remind`; requests for the agent to perform work at a specified time use `reminders` with `kind=task`. Relative times must be resolved from the current local date/time and timezone in context; ask if the time cannot be determined confidently. No duplicate reminder store or scheduler is added.
- The task store is included in server data export. No task scheduler or autonomous execution is introduced.
- Server store/API/agent-tool tests and Web Today create/edit/complete/reopen/delete controls have been added. Android, iOS and Web Today clients now load the same server-owned task list and support create, edit, complete, reopen and confirmed delete. iOS decoder coverage and Android client request tests have been added. None of these tests or platform builds have been executed yet.


## Natural-language routing acceptance (2026-12-26)

- Added explicit tool descriptions and system-prompt rules to separate ordinary checklist tasks from scheduled reminders.
- Added Chinese and English examples for both paths. Plain deadlines such as “周五前提交报告” create a Task; “周五上午提醒我提交报告” creates a Reminder(kind=remind); scheduled work such as “明天八点帮我查天气” uses Reminder(kind=task).
- The Task due date is metadata only and never wakes the scheduler or sends a notification.
- Added a focused tool-description regression test and the product acceptance matrix at `docs/myagent/INTENT_ROUTING_ACCEPTANCE.md`.
- Existing ReminderStore, scheduler, delivery outbox, and reminder REST endpoints are reused; no second scheduler or reminder store was added.
- Added a server-level test for Agent-created tasks using the shared store, including due date, priority and completion updates. Android and iOS task editors now use native date/time pickers, clearable optional deadlines, and local-time display; both serialize an explicit UTC offset for server storage. Added Android timezone-formatting and iOS date-picker conversion tests. Automated tests and real-model end-to-end intent-routing evaluation remain unexecuted. Tool-description tests are not proof that every model phrasing routes correctly.
