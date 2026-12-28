# Personal Agent MVP

## Product goal

Build a mobile-app-first Personal AI Assistant on top of nanoMuse. The phone app is the primary product and the main daily entry point; the web app is a companion for larger-screen access, memory review, and task management. The first release should deliver a coherent mobile assistant journey rather than duplicate every nanoMuse capability.

## Target user and problem

A person who wants a phone-based assistant to understand natural-language and voice requests, remember useful personal context, manage everyday plans, and offer timely help. The product must make stored memories visible and controllable on mobile, with a companion web experience where useful.

## MVP scope

### P0: Core mobile experience

- A phone-first Personal Agent app experience with clear assistant identity and mobile navigation.
- Voice-first conversation, with text input always available as a fallback.
- Conversation powered by the existing nanoMuse agent/runtime and model configuration.
- Mobile-friendly permission onboarding with clear explanations of microphone, notifications, and any other device access.
- First-run explanation of what may be stored and how the user can inspect or remove it.
- Core screens designed for one-handed use and quick access from a phone.

### Companion web experience

- A responsive web client for account access, conversation continuity, memory review, and task management.
- Keep core assistant capabilities consistent across app and web where the runtime supports them; web is a companion, not the primary product surface.

### P1: Personal memory

- Reuse nanoMuse's existing memory store and retrieval APIs rather than creating a competing memory database.
- Add a Personal Agent memory view that groups useful facts into profile, preferences, people/relationships, routines, and notable events.
- Display source, created/updated time, and confidence when those fields exist in the underlying data.
- Support user review and deletion through existing supported memory operations.
- Do not infer sensitive traits or present uncertain model guesses as facts.

### P1: Tasks and calendar

- Reuse existing goals, reminders, and calendar capabilities where available.
- Support natural-language task capture and clear confirmation before creating or changing calendar items.
- Show upcoming items and task status in a compact mobile-friendly view; provide fuller management on web.

### P2: Proactive assistance

- Start with bounded, explainable triggers: upcoming schedule reminders and a daily briefing.
- Make each proactive item traceable to a schedule, task, or user-approved memory.
- Provide controls to pause proactive messages and adjust quiet hours.
- No unbounded autonomous loop or external side effects without user approval.

## Platform strategy

- Primary: Android/iOS mobile app, designed around voice interaction, quick capture, notifications, and on-the-go assistance.
- Companion: responsive web experience for larger-screen conversations, memory review, and task/calendar management.
- Shared: one account and one Agent runtime with synchronized conversations, memories, tasks, and preferences where supported.
- Android and iOS device integrations (such as contacts, calendar, location, notifications, microphone, and background execution) must be assessed and implemented separately according to each platform's permissions and restrictions.
- Do not assume the existing web client can provide native mobile capabilities. First inspect the repository's current mobile/PWA support and API boundaries; then choose the app implementation approach based on evidence. Do not commit to a WebView wrapper, React Native, Capacitor, or fully native app before that assessment.
- Do not claim native OS integration until it has been implemented and tested on real devices.

## Core interaction flow

1. User speaks or types in the mobile app; the companion web client also supports text input and voice where available.
2. Agent interprets intent and extracts required parameters.
3. If required information is missing, ask one concise follow-up question.
4. Before a consequential action, show what will happen and request confirmation.
5. Execute through the existing agent/tool/approval path.
6. Summarize the outcome and, where appropriate, offer to save a useful memory.

## Product principles

- User control: inspect, correct, and delete personal memories.
- Explainability: show why a memory or proactive suggestion appeared.
- Privacy by default: minimize collection and avoid exposing secrets in logs or UI.
- Safe execution: preserve nanoMuse's existing approval and risk-check boundaries.
- Honest capability claims: label browser-dependent speech and unfinished integrations accurately.

## Acceptance criteria

- The mobile app provides a usable primary assistant journey on supported Android/iOS test devices.
- A user can complete a voice or text conversation in the mobile app; text remains available if speech is unavailable or permission is denied.
- The companion web app supports text conversation and the agreed memory/task management flows.
- The UI clearly distinguishes assistant replies, proposed actions, approvals, and completed results.
- The user can inspect and delete stored memories using supported runtime operations.
- The user can create a task or reminder and see its resulting status.
- Proactive reminders can be paused and do not perform irreversible actions.
- Mobile permission denial, app backgrounding/resume, and notification behavior are tested on real devices for each supported platform.
- Web build, type checks, and relevant automated tests pass.

## Implementation approach

1. Preserve upstream nanoMuse architecture and security boundaries.
2. Work only on the `feature/myagent-mvp` branch.
3. Inspect the existing repository for mobile app scaffolding, PWA support, responsive layouts, voice support, API contracts, and platform integration points before choosing the mobile implementation approach.
4. Map the existing web routes, state store, API contracts, memory UI, goals/reminders UI, and voice support before changing code.
5. Implement the smallest end-to-end vertical slice first: mobile app entry point + conversation + visible memory/task affordances, while keeping the companion web experience functional.
6. Add tests alongside each change; validate mobile behavior on actual supported devices and rebuild committed web static assets when required by repository conventions.

## Open implementation questions

- Does the repository already contain mobile app scaffolding, PWA support, or native integration code?
- Which existing web screens and API contracts can be reused without duplicating state?
- Which memory fields are guaranteed by the current store schema, and which are optional?
- Which calendar/reminder actions are exposed through the current runtime API?
- What voice input/output support exists today, and what native capabilities will each mobile platform require?
- Based on repository evidence, which mobile implementation route offers the best balance of reuse, user experience, and maintenance cost?

## Current implementation status (2026-12-26)

- Native Android and iOS now have a distinct Today destination, separate from Feed and Goals.
- Web now has a Today destination in its phone-style bottom bar and desktop sidebar.
- Today aggregates today's calendar events, active reminders/routines, proactive follow-ups (including waiting replies), goal next steps and check-ins.
- Existing reminder fire/cancel endpoints are reused. “Run now” hands the reminder/routine to the agent; it is not presented as user task completion.
- All three surfaces reuse existing runtime stores and API contracts; no second scheduler or Today database was introduced.
- Standalone checklist Tasks now have a separate SQLite store and authenticated REST API, with create/edit/complete/reopen/delete operations across Web, Android and iOS. Tasks remain separate from Goals and scheduled Reminders. Calendar editing is not included.
- Source-level implementation and automated tests have been added, but platform builds and test suites have not yet been run. Do not describe this release as validated until Android, iOS and Web checks pass.



### Additional implementation status (2026-12-26)

- Task due dates and priorities can be created and edited in Web, Android and iOS. Native clients use date/time pickers, display deadlines in device-local time, and serialize explicit offsets; a due date is a deadline only and does not schedule a notification.
- Natural-language tool guidance now distinguishes plain to-dos/deadlines from explicit time-based reminders and scheduled agent work, with Chinese and English examples.
- Existing ReminderStore, scheduler and delivery outbox are reused for reminders; no duplicate reminder infrastructure is introduced.
- Reminder timezone: Web chat reports the browser IANA timezone on each message; Android/iOS native prompts use the device timezone. The server passes the active conversation timezone to the reminder tool, and recurring reminder records persist their timezone for DST-aware scheduling. Legacy reminders without a timezone retain server-local behavior.
- Recurring reminders now store an explicit IANA timezone (for example `Asia/Shanghai` or `America/Los_Angeles`) when known; cadence calculation preserves that timezone and follows daylight-saving transitions. The agent must ask the user when the timezone is unknown rather than silently using the server timezone. Existing reminders without a timezone retain legacy server-local behavior until edited or recreated.
- The acceptance matrix is documented in `docs/myagent/INTENT_ROUTING_ACCEPTANCE.md`.
- Automated tests, Web checks, Android Gradle build/tests, iOS build/XCTest, and physical-device validation remain unexecuted in the current environment. The implementation is source-committed but not runtime-verified.

## Client timezone propagation

- Web chat sends the browser's IANA timezone with every REST or WebSocket message. The server validates it, applies it to the active conversation's agent context, and the reminders tool inherits it when a schedule is created without an explicit timezone argument.
- Android and iOS native agent prompts use the device timezone (TimeZone.getDefault().id / TimeZone.current.identifier) and explicitly instruct the agent to resolve relative dates, times, reminders, and recurring schedules in that timezone.
- The reminder record stores the selected IANA timezone, so future recurring executions do not depend on the device remaining online or on the server's timezone. The active chat's transient timezone context is refreshed on each Web message; after a restart the next message supplies it again.
- If no client timezone is available, the agent must not infer it from the server. It should ask before creating a recurring schedule.
