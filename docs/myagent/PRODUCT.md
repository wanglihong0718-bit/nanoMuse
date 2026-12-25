# MyAgent MVP

## Product goal

Build a mobile-app-first Personal AI Assistant experience on top of nanoMuse, with a companion web experience for access, review, and management. The phone app is the primary product: voice-first interaction, personal context, everyday tasks, and timely assistance. The first release should demonstrate a coherent mobile user journey rather than duplicate every nanoMuse capability.

## Target user and problem

A person who wants a phone-based assistant to understand natural-language and voice requests, remember useful personal context, manage everyday plans, and offer timely help. The product must make stored memories visible and controllable on mobile, with a companion web experience where useful.

## MVP scope

### P0: Core mobile experience
- A phone-first MyAgent app experience with a clear assistant identity and mobile navigation.
- Voice-first conversation, with text input always available as a fallback.
- Text conversation using the existing nanoMuse agent/runtime and model configuration.
- Mobile-friendly permission onboarding and clear explanations of microphone, notification, and other device access.
- A first-run explanation of what is stored and how the user can inspect or remove it.

### Companion web experience
- A responsive web client for account access, conversation continuity, memory review, and task management.
- Keep core assistant capabilities consistent across app and web where the runtime supports them; do not make web the primary product surface.

### P1: Personal memory
- Reuse nanoMuse's existing memory store and retrieval APIs rather than creating a competing memory database.
- Add a MyAgent-facing memory view that groups useful facts into profile, preferences, people/relationships, routines, and notable events.
- Display source, created/updated time, and confidence when those fields exist in the underlying data.
- Support user review and deletion through existing supported memory operations.
- Do not infer sensitive traits or present uncertain model guesses as facts.

### P1: Tasks and calendar
- Reuse existing goals, reminders, and calendar capabilities where available.
- Support natural-language task capture and clear confirmation before creating or changing calendar items.
- Show upcoming items and task status in a compact dashboard.

### P2: Proactive assistance
- Start with bounded, explainable triggers: upcoming schedule reminders and a daily briefing.
- Make each proactive item traceable to a schedule, task, or user-approved memory.
- Provide controls to pause proactive messages and adjust quiet hours.
- No unbounded autonomous loop or external side effects without user approval.

## Platform strategy

- Primary: mobile app, designed around voice interaction, quick capture, notifications, and on-the-go assistance.
- Companion: responsive web experience for larger-screen conversations, memory review, and task/calendar management.
- Shared: one account and one Agent runtime with synchronized conversations, memories, tasks, and preferences where supported.
- Device integrations such as contacts, calendar, location, notifications, and background execution must be permission-based, platform-specific, and introduced incrementally. Do not claim native OS integration until implemented and tested.

## Core interaction flow

1. User speaks or types in the mobile app; the companion web client also supports text input and voice where available.
2. Agent interprets intent and extracts required parameters.
3. If required information is missing, ask one concise follow-up question.
4. Before a consequential action, show what will happen and request confirmation.
5. Execute through the existing agent/tool/Sentinel path.
6. Summarize the outcome and, where appropriate, offer to save a useful memory.

## Product principles

- User control: inspect, correct, and delete personal memories.
- Explainability: show why a memory or proactive suggestion appeared.
- Privacy by default: minimize collection and avoid exposing secrets in logs or UI.
- Safe execution: preserve nanoMuse Sentinel approvals and never bypass its risk checks.
- Honest capability claims: label browser-dependent speech and unfinished integrations accurately.

## Acceptance criteria

- A user can open the web app and complete a text conversation with the configured model.
- The UI clearly distinguishes assistant replies, proposed actions, approvals, and completed results.
- The user can inspect and delete stored memories using supported runtime operations.
- The user can create a task or reminder and see its resulting status.
- Proactive reminders can be paused and do not perform irreversible actions.
- The web build, type checks, and relevant automated tests pass.

## Implementation approach

1. Preserve upstream nanoMuse architecture and security boundaries.
2. Work only on the `feature/myagent-mvp` branch.
3. Map the existing web routes, state store, API contracts, memory UI, goals/reminders UI, and voice support before changing code.
4. Implement the smallest vertical slice first: MyAgent entry point + conversation + visible memory/task affordances.
5. Add tests alongside each change and rebuild committed web static assets when required by repository conventions.

## Open implementation questions

- Which existing web screens can be composed into the MyAgent landing view without duplicating state?
- Which memory fields are guaranteed by the current store schema, and which are optional?
- Which calendar/reminder actions are exposed through the current runtime API?
- Is speech input/output already supported in the web client, or should browser-native APIs be used as a progressive enhancement?
