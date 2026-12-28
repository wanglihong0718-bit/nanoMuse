# Personal Agent: repository implementation audit

**Branch:** `feature/myagent-mvp`  
**Audit date:** 2026-12-25  
**Purpose:** Record what the nanoMuse fork already provides before implementing the Personal Agent product layer.

## Executive finding

The repository already contains native Android and iOS applications, a responsive React web client, and a shared Python agent/runtime. A new mobile application does not need to be created from scratch. The most cost-effective route is to reuse the existing native clients and runtime, then simplify and configure their product experience around Personal Agent.

This audit is based on source and documentation inspection. It is not a claim that the current fork already satisfies the Personal Agent MVP acceptance criteria.

## Existing platform foundations

| Product area | Existing implementation | Implication for Personal Agent |
|---|---|---|
| Android app | Native Kotlin / Jetpack Compose app under `android/src/android` | Reuse native app shell, permissions, notifications, voice and device integrations. |
| iOS app | Native SwiftUI app under `android/src/ios` | Reuse the iPhone app and its platform-specific integrations. |
| Web companion | React + TypeScript + Tailwind under `web/src` | Reuse for larger-screen chat, memory review and task management. |
| Agent runtime | Python agent loop and tool system under `nanomuse/agent` and `nanomuse/tools` | Keep one execution and safety model instead of duplicating agent logic in clients. |
| Memory | SQLite-backed memory store and consolidation under `nanomuse/memory` | Reuse the current store first; validate fields and lifecycle before adding schema. |
| Goals and reminders | Goals store, reminder store, scheduled-task support and mobile notification code | Reuse for task capture, reminders and bounded proactive assistance. |
| Voice | Native voice input/output components exist on both mobile platforms; web has browser-side dictation support | Prefer native voice on phones; treat browser speech as a web fallback. |
| Device integrations | Android and iOS contain separate platform code for permissions and device capabilities | Implement and test Android and iOS integrations separately. |

## Source locations inspected

- `docs/architecture.md`: agent loop, Sentinel, memory, goals, server and UI protocol.
- `docs/android.md` and `docs/ios.md`: native app architecture, platform constraints and build process.
- `android/src/android/app/src/main/java/io/github/nanomuse/ui/home/NanoMuseHome.kt`: Android mobile home shell and tab composition.
- `android/src/android/app/src/main/java/io/github/nanomuse/ui/home/HomeTab.kt`: Android bottom navigation.
- `android/src/ios/NanoMuse/NanoMuseFirstRun.swift`: iOS first-run flow.
- `android/src/ios/NanoMuse/NanoMuseAgentPage.swift`: iOS agent profile and activity surface.
- `web/src/App.tsx`: responsive web navigation and screen composition.
- `web/src/screens/ChatScreen.tsx`, `MemoryScreen.tsx`, and `GoalsScreen.tsx`: web chat, memory and goal experiences.
- `nanomuse/server/api.py` and `docs/app.md`: server API and client integration contract.

## Product gaps to address

1. **Product focus:** the upstream app exposes a broad agent/workbench feature set. Personal Agent needs a simpler everyday-assistant entry point and navigation.
2. **Memory experience:** existing memory operations are reusable, but Personal Agent needs a clear user-facing structure for profile facts, preferences, people, routines and notable events, with source and confidence shown only when available.
3. **Task experience:** connect natural-language capture to the existing goals/reminders capabilities with explicit confirmation and a clear result.
4. **Proactive assistance:** begin with bounded, explainable reminders and a daily briefing. Do not introduce an unbounded autonomous loop.
5. **Cross-platform consistency:** Android, iOS and web should share product concepts while respecting native permission and background-execution differences.
6. **Brand and licensing:** retain upstream attribution and GPL-3.0-or-later obligations. Do not alter package IDs, protocol identifiers or upstream-owned files casually.

## Implementation sequence

### Phase 1: safe product layer

- Keep all work on `feature/myagent-mvp`.
- Preserve upstream agent execution, Sentinel approval gates and existing data stores.
- Define a compact Personal Agent information architecture around Chat, Today, Memory and Tasks.
- Map existing screens and APIs to those product areas before replacing navigation.
- Add a Personal Agent system/persona configuration without hard-coding API keys or private user data.

### Phase 2: mobile-first vertical slice

- Make the phone's first-run and home experience clearly communicate Personal Agent.
- Deliver voice/text conversation using the existing native clients.
- Make memory review and deletion easy to reach.
- Capture tasks/reminders through natural language and confirm consequential changes.
- Keep the web client as a companion for memory and task management.

### Phase 3: validation

- Run the repository-prescribed Android unit/build checks and iOS Xcode build on a macOS runner.
- Run web lint, typecheck, tests and production build.
- Test microphone and notification permission paths, background/resume behavior and memory deletion on real devices.
- Report only test results that were actually run; do not imply real-device validation from source inspection.

## Constraints and current limitations

- GitHub source edits can be committed from this workflow, but a successful GitHub commit is not the same as a successful app build.
- Android builds require the repository's JDK/NDK and native dependency setup.
- iOS builds require macOS and Xcode.
- Device-specific permission, notification and background behavior requires real Android/iOS devices.
- No model API key is to be committed to source control or embedded in the web client.

## Next engineering task

Trace the existing Android home shell, iOS home/navigation composition and web navigation in detail. Then implement the smallest shared Personal Agent product layer without replacing the underlying runtime or breaking existing chat, memory, goals and safety flows.


## Development progress

### Implemented: Personal Agent behavior guidance

- Added a dedicated `Personal Agent behaviour` section to the shared agent system prompt in `nanomuse/prompts.py`.
- The guidance asks the agent to distinguish common request intents, identify required task inputs, ask one concise clarification when essential, and verify completion before reporting success.
- Added memory quality guidance: prioritize durable and useful information, distinguish explicit facts from uncertain inferences, avoid secrets and sensitive-trait inference, and update rather than duplicate corrected memories.
- Added bounded proactive-assistance guidance based on user-approved reminders, scheduled tasks and goals.
- Added `test_personal_agent_guidance_is_in_system_prompt` in `tests/test_agent.py` to check that the runtime includes these instructions in its system prompt.

**Validation status:** Source changes are committed. The automated test has been added but has not yet been executed in a project build environment. No Android APK, iOS build or real-device test has been produced at this stage.


### Implemented: Personal Agent app display name

- Android launcher/app label now displays **Personal Agent** through the shared `app_name` resource.
- iOS main app display name now displays **Personal Agent**; the Share extension and Files provider display names use matching Personal Agent branding.
- Internal package identifiers, bundle identifiers, source module names, upstream protocol identifiers and repository/package names are intentionally unchanged to avoid breaking app identity, upgrades, sync or integrations.

**Validation status:** The resource/project-file edits are committed. Android/iOS builds have not yet been run, so the display-name change still needs platform build validation.


### Follow-up: localized Android app name

- Updated the Android launcher name in the base and translated `strings.xml` resources so the app does not revert to the upstream name when the device language changes.
- Existing translated resources that already used **Personal Agent** were left unchanged.
- No package/application ID or protocol identifier was changed.

**Validation status:** Resource edits are committed. A build and language-switch smoke test are still pending.


### Verified navigation baseline: mobile and web (2026-12-25)

The following details were checked directly in the current branch source. They refine the earlier high-level audit and should guide the next UI change.

#### Android

- The native Android app already opens into the main conversation. The chat remains composed while other tabs are shown, preserving the current conversation state.
- The current bottom navigation is **Chat / Feed / Ideas / Goals / Library** (ui/home/HomeTab.kt).
- The corresponding pages are wired in ui/home/NanoMuseHome.kt.
- **Library is not the memory manager**: ui/library/LibraryTab.kt scans agent-created artifacts and media files. It must not be relabeled as Memory.
- Goals includes the existing routine/scheduled-task entry points. The overflow menu on Goals links to the full scheduled-task list.
- The chat page receives the existing MemoryRepository, but this does not by itself provide a dedicated, user-facing memory review screen on Android.
- Therefore, the next Android navigation change should not simply rename the five existing tabs. A real Memory destination and its supported read/delete operations must be mapped first; then the mobile information architecture can be changed without hiding or misrepresenting upstream capabilities.

#### Web companion

- web/src/App.tsx already lazy-loads dedicated MemoryScreen, GoalsScreen, and ChatScreen components.
- The web store supports a memory tab route, and the app renders MemoryScreen when that tab is selected.
- This is a useful starting point for defining the memory experience consistently, but the web implementation still needs to be compared with the underlying memory API and Android/iOS capabilities before claiming full feature parity.

#### iOS

- The native iOS first-run flow is implemented in NanoMuseFirstRun.swift and includes model/provider setup and notification onboarding.
- The agent profile/activity surface in NanoMuseAgentPage.swift exposes a Memory file card, but this source inspection does not establish that it is equivalent to the web memory review and deletion workflow.
- The iOS home tab/navigation owner still needs to be traced before making cross-platform navigation changes.

#### Immediate next implementation step

1. Trace the exact web MemoryScreen data contract and the memory repository operations available to Android/iOS.
2. Trace the iOS home tab/navigation owner and its current destinations.
3. Define a single Personal Agent navigation model around **Chat, Today, Memory, and Tasks**, mapping each destination to a real existing or newly implemented screen.
4. Implement and validate one platform at a time. Do not label Feed, Ideas, Library, or a file export surface as Today/Memory/Tasks unless the page actually fulfills that role.

**Validation note:** This is a source-level audit only. No app build, automated test, emulator test, or real-device test was run as part of this audit update.


### Verified memory capability boundary (2026-12-25)

The memory screens and storage abstractions are not yet one interchangeable UI/API across clients. This matters before adding a Memory tab.

- The web MemoryScreen calls the server endpoints GET /api/memory, GET /api/memory/changes, POST /api/memory, DELETE /api/memory/{id}, POST /api/memory/tidy, and POST /api/memory/changes/{id}/restore. It presents categorized MemoryItem records, source/time metadata, forget, tidy-up and undo.
- Android's MemoryRepository currently manages markdown files: GLOBAL.md, USER.md and dated daily logs. It exposes file listing/read/write/delete and entry-level revoke/replace operations. It does not expose the same categorized MemoryItem / MemoryChange API used by the web screen.
- iOS home navigation currently mirrors Android's five tabs (Chat / Feed / Ideas / Goals / Library). Its current Library room is not a dedicated structured memory review screen either.
- The Android and iOS agent profile surfaces expose memory-related file access, but that is not equivalent to the web MemoryScreen's categorized memory list, change history and undo flow.

**Implementation decision:** Do not copy the web MemoryScreen labels onto Android/iOS while silently backing them with a different, file-level model. First define a shared memory contract and decide whether mobile will consume the existing server memory endpoints or present the native markdown memory files as a clearly labeled, narrower experience. Preserve current file-level edit/revoke safety boundaries. The preferred Personal Agent direction is a consistent, structured memory experience, so API parity should be addressed before presenting it as complete.

**Validation note:** This finding is based on source inspection only. No endpoint integration test, Android/iOS build, or device test was run.


### Implemented: Android native Memory file review (2026-12-25)

A first native Memory destination has been added to the Android home navigation, immediately after Chat.

- Added `HomeTab.MEMORY` and connected it to the new `MemoryTab` screen.
- The screen reads the existing `MemoryRepository` rather than creating a second store.
- It lists the on-device `GLOBAL.md`, `USER.md` and dated daily memory files, with available modified-time, size and preview metadata.
- Tapping a file opens its current contents for review.
- `USER.md` and dated daily files can be deleted only after an explicit confirmation. The global long-term memory file is not deletable from this screen.
- Added English default strings and Simplified Chinese strings; other Android locales fall back to the default resources.
- File listing, reading and deletion are performed on the IO dispatcher rather than blocking the UI thread.

**Important product boundary:** This is a native file-level review surface, not yet the structured memory profile requested for Personal Agent. It does not yet group facts into profile/preferences/people/routines/events, show confidence or source lineage for individual facts, provide entry-level edit/forget for historical notes, or synchronize the same categorized data contract as Web. The UI explicitly tells users it is showing source files, not categorized profile facts. The Web memory screen and mobile file-backed store still need a shared contract before feature parity can be claimed.

**Validation status:** Source files and resource edits were committed to `feature/myagent-mvp` and are being read back for verification. Android build, unit tests, emulator testing and real-device testing have not been run in this environment. This change must not be treated as build-verified until CI or a build environment reports a result.


### Implemented: iOS native Memory destination (2026-12-25)

- Added a Memory destination immediately after Chat in the iOS home tab model and bottom navigation.
- Reused the existing `MemoryManagementView` inside a navigation stack rather than creating a second iOS memory store or a duplicate editor.
- The reused screen already lists `GLOBAL.md` and the other Markdown memory files, supports opening/editing file contents, and supports deleting non-global files. It also retains its existing global memory-enabled toggle and iCloud sync action when available.
- This is still a file-backed management experience, not the structured/categorized profile memory contract used by the Web client. The Android screen currently offers review and confirmed deletion; the iOS screen also has file editing. The two native clients therefore do not yet have identical interaction parity.

**Validation status:** Swift source changes were committed and read back. No Xcode build, simulator test or real-device test has been run. The repository's inspected Android workflow builds Android only; the general CI workflow covers Python/Web/relay paths and is not an iOS build result.



### Structured memory contract established (2026-12-25)

- Added `docs/myagent/MEMORY_CONTRACT.md` to record the existing structured memory item, change-history, and REST endpoint contract.
- Confirmed the canonical item fields from the server and Web types: `id`, `content`, `category`, `created_at`, `source`, and optional `updated_at`.
- Confirmed change history supports merge/rewrite/drop/forget records and restore; clients must tolerate unknown category and action values.
- Added `tests/test_memory_api_contract.py` to cover add/list/forget/change-history/restore behavior and forward-compatible categories.
- This does **not** yet connect Android or iOS to the structured API. Their current Memory tabs still manage local Markdown files. A mobile API client/authentication and account/session lifecycle must be traced before implementing that integration.

**Validation status:** Both new files were read back from the feature branch. The new pytest file has not been executed in this environment, and no CI result has been obtained. Do not treat the tests as passing until a workflow or local test run confirms it.


### Native-to-server connectivity boundary (2026-12-25)

- The structured `/api/memory` endpoints are served by the Python app server launched with `nanomuse serve` (default loopback port 8787); remote devices require an intentional LAN bind and the app-server bearer token.
- Android/iOS `NanoMuseCloud` clients talk to the separate Cloud relay's `/v1/…` API. Its `nm_…` provider key is not the Python app-server token, and the relay is not the host for `/api/memory`.
- No existing native pairing flow for the Python app-server URL/token has been verified. Therefore native structured-memory API calls must not be wired to `NanoMuseCloud.baseURL` or its provider key.
- Next implementation slice: define secure server pairing (URL + server token), persistence/keychain storage, account/server switch semantics, LAN/HTTPS guidance, and connection/error states; then implement the shared REST client and native structured-memory views.


### Server connection probe contract (2026-12-25)

- Confirmed `GET /api/health` is an unauthenticated reachability probe. Its response includes `ok`, server `version`, and whether authentication is enabled (`auth`). It does not grant access to personal data.
- Confirmed `GET /api/state` and `GET /api/memory` use the bearer-token auth dependency. A client should first call health to distinguish an unreachable server from a reachable server, then make an authenticated request to verify credentials.
- Extended `tests/test_memory_api_contract.py` with a handshake test: health remains available without credentials while the protected state endpoint returns 401 when the bearer token is absent.
- Android's existing `EncryptedPrefsFactory.safeCreate` deliberately has a plaintext fallback after encryption failures. It must **not** be used for the new app-server token. The pairing store must fail closed if secure storage is unavailable.
- No reusable general-purpose iOS Keychain pairing abstraction was confirmed in the inspected native sources. The Cloud sign-in/session store remains a separate credential domain.

**Validation status:** The test source and this audit update are committed and read back. Pytest has not been run; no workflow run was returned for this commit. Native pairing UI/client work remains pending.

### Android app-server credential storage foundation (2026-12-26)

- Added `AppServerCredentialStore` for the Python app-server pairing record (base URL + bearer token).
- The record is encrypted with AES-256-GCM. Its per-install key is generated and held by Android Keystore; only IV, version, and ciphertext are persisted in app-private SharedPreferences.
- This store deliberately does not use `EncryptedPrefsFactory.safeCreate`: that existing helper may fall back to plaintext SharedPreferences after a Keystore failure. This new store fails closed instead.
- Added an Android instrumentation test for save/load round-trip, absence of the plaintext token in persisted preference values, and clear behavior.
- This is a storage primitive only. No connection settings UI, URL validation, network request, or structured-memory API integration has been wired yet. The next implementation step is a connection manager that enforces HTTPS for remote hosts, allows HTTP only for loopback/private-LAN addresses under an explicit trusted-network assumption, calls `/api/health`, and then verifies the bearer token against a protected endpoint without logging it.

**Validation status:** Source files have been created on `feature/myagent-mvp` and must be read back. The Android instrumentation test has not been executed; no Android build or device result is available yet.

### Android app-server connection probe (2026-12-26)

- Added `AppServerConnectionClient` to validate a server base URL and perform the two-step pairing handshake: unauthenticated `GET /api/health`, followed by authenticated `GET /api/state`.
- The client requires the health response to identify a Personal Agent server and report authentication enabled before attempting the protected request. A 401/403 is surfaced as an invalid token; server response bodies and bearer credentials are not returned in errors.
- Redirect following is disabled so the credential check cannot silently follow a server redirect. Requests have bounded connect/read/call timeouts.
- URL policy: HTTPS is required for non-private hosts; plain HTTP is restricted to localhost, loopback IPv4, and RFC1918 IPv4 literals. URLs with user-info, query, fragment, or a non-root path are rejected. This assumes an HTTP private-LAN endpoint is on a trusted local network; it is not suitable for untrusted Wi-Fi.
- Added JVM tests for URL policy, destination-changing URL rejection, health/auth request sequence, invalid-token handling, and refusing servers with authentication disabled.

**Validation status:** The Android connection client and tests were read back from the feature branch. Neither JVM tests nor Android instrumentation tests have been executed, and no Android build has been run. The Android Settings UI and secure credential-store wiring were implemented in a later step; see the subsequent progress entries. iOS implementation was pending at this point in the timeline.


### Android app-server pairing settings UI (2026-12-26)

- Added an Android Settings entry for **Personal Agent server** and a dedicated connection screen, wired through the app navigation.
- The screen loads an existing pairing record from `AppServerCredentialStore`, masks the bearer token in the input field, and runs the connection handshake off the main thread.
- Credentials are saved only after the server passes both checks (`/api/health` and authenticated `/api/state`). If secure persistence fails, the UI reports that nothing was saved. The user can explicitly disconnect to clear the saved record.
- The screen distinguishes saved-but-not-reverified credentials from a connection that has just been verified. It provides user-facing errors for invalid URLs, remote HTTP, unreachable/wrong servers, invalid tokens, disabled server authentication, and server errors.
- Added English and Simplified Chinese strings. The app-server pairing remains separate from the Cloud relay sign-in and key.

**Validation status:** The screen, Settings entry, navigation route, and both locale resource files were read back from the feature branch. No Android build, JVM test, instrumentation test, emulator test, or real-device test has been run. The screen currently verifies and stores pairing credentials only; it does not yet fetch structured memory. iOS Keychain storage and pairing UI remain pending.


### Android structured memory API integration (2026-12-26)

- Added `AppServerMemoryClient` for the existing Python app-server endpoints: list structured memories, load change history, forget a memory, and restore a change. Requests use the separately paired app-server bearer token; the client first re-verifies the server/auth handshake and does not expose response bodies or credentials in UI errors.
- Updated the Android Memory tab to use the structured server memory when app-server credentials are configured. Memories are grouped by category, with source and creation/update time shown; unknown categories are preserved and displayed rather than filtered out.
- Added explicit confirmation before forgetting a memory. Successful forget switches to change history, where not-yet-restored changes can be undone. Refresh is available for reloading server data.
- Kept the existing Markdown file manager as a separately labelled local-memory-files view when no app server is paired. The Memory tab links to the server pairing settings; it does not silently mix Markdown files with structured facts.
- Added JVM tests for structured item parsing (including a future/unknown category), authenticated GET and DELETE calls, change-history parsing, and restore POST behavior.
- Added English and Simplified Chinese UI strings and wired the Memory tab to the server-pairing settings route.

**Validation status:** All new/updated source, test, navigation, and resource files were read back from `feature/myagent-mvp`. The JVM tests have not been executed; no Gradle build, emulator test, or real-device test has been run. The current screen does not yet support adding/editing structured memories or the server's tidy preview/apply flow. iOS structured-memory integration was implemented in a later step; see the following progress entry.

### Implemented: iOS app-server pairing and structured memory first slice

- Added a separate Python app-server pairing flow to iOS Memory settings; it does not reuse the nanoMuse Cloud relay URL or credential.
- Pairing credentials are stored in a device-only Keychain item. The token is not stored in UserDefaults or synchronizable iCloud Keychain.
- Pairing checks GET /api/health and authenticated GET /api/state before saving. Redirects are disabled for these requests.
- Remote hosts require HTTPS; plain HTTP is limited to hosts recognized as private/local by the existing iOS network policy.
- iOS Memory now loads structured items and change history from the shared API, groups items by category while preserving unknown category names, displays source and timestamps, confirms forget, and supports undo for changes not already restored.
- The prior Markdown file editor remains available as a clearly separate “Local Markdown files” destination.
- Added iOS unit tests for private-LAN/HTTPS URL policy, rejection of unsafe server URLs, preservation of unknown memory categories, and decoding of change-history records with additional server fields.

**Validation status:** The Swift source and test files were committed and read back from the feature branch. The XCTest cases have not been executed; no Xcode build, simulator run, or physical-device test has been executed. The structured-memory first slice still has no add/edit or tidy-up controls, and cross-platform behavior has not been runtime-validated.

### Implemented: shared memory editing and native tidy-up controls (2026-12-26)

- Added authenticated `PATCH /api/memory/{id}` accepting `content`, `category`, or both. The route rejects empty patches and missing IDs, returns the canonical updated item, and publishes a memory change event.
- Updated `MemoryStore.update` to snapshot the old item and write an undoable `rewrite` history record in the same SQLite transaction as the edit. The item ID and creation time are preserved; `updated_at` is refreshed and stale embeddings are invalidated when content changes.
- Android and iOS clients now support manual memory creation and editing through the shared REST contract.
- Both native clients support a dry-run tidy preview followed by explicit confirmation before applying a tidy pass. Results can be undone from change history.
- Web now exposes edit controls using the same PATCH endpoint. Existing add, forget, tidy, and undo flows remain.
- Added Python API contract tests for edit validation, canonical response fields, rewrite history, and undo. Added Android request tests for create/edit/tidy, an iOS tidy-report decoding test, and a Web screen test for editing while preserving an unknown category.

**Validation status:** Source, tests, and documentation were committed and read back from the feature branch. Python pytest, Android Gradle tests/build, Web typecheck/tests/build, and Xcode/XCTest/simulator/device validation have not been executed in this environment. Do not treat these changes as runtime-verified.

## Product contract: Today and Tasks (2026-12-26)

Added `docs/myagent/TODAY_TASKS_CONTRACT.md` before implementing the next screen. It records the current backend ownership and prevents a second scheduler/store from being introduced.

- Today is a distinct daily action center; Feed remains an activity/content stream.
- Goals remain long-horizon outcomes; they are not relabelled as Tasks.
- Existing sources to aggregate: calendar, ReminderStore reminders/routines, goal next steps/check-ins, follow-ups and triggers.
- Existing `POST /api/reminders/{id}/fire` hands work to the agent; it is not a user-completed checkbox. The first Today UI must not present it as “complete task”.
- Calendar is read-only in this first release. Reminder/routine creation continues through the existing chat flow; Today can show, refresh, fire and cancel existing items.
- The Today UI is not yet implemented on Android, iOS or Web. The contract explicitly defers a separate checklist-task entity and two-way calendar editing.
- Implementation must use the paired Python app-server URL/token, not the Cloud relay credentials; unpaired state must link to the existing pairing setup.

## Implemented: native Today agenda (2026-12-26)

Added the first Android and iOS Today surfaces, reusing existing app-server APIs and stores rather than creating another scheduler.

- New shared client behavior on both platforms loads `GET /api/calendar?days=1` and `GET /api/upcoming`, after verifying the existing app-server pairing.
- Today presents calendar events, active reminders/routines, proactive follow-ups, goal next steps and goal check-ins as separate sections.
- Explicit reminder actions use the existing `POST /api/reminders/{id}/fire` and `DELETE /api/reminders/{id}` endpoints. The UI labels the fire action as “Run now”; it does not misrepresent it as marking a task complete.
- Unpaired clients show a server-connection prompt. Android and iOS both use the existing secure app-server credential storage.
- Android adds a Today bottom-tab destination and English/Simplified Chinese strings; iOS adds a Today tab and SwiftUI room.
- Added Android JVM client tests for response parsing, authenticated requests, fire/cancel and token failures; added an iOS decoder test.
- Static verification: Android English/Chinese string resources have no duplicate keys and all Today screen string references exist. Key Android/iOS files were read back from the branch.
- Still unverified: Gradle build/tests, Xcode build/XCTest, simulator/device behavior. GitHub Actions currently has no recorded workflow runs for the branch head. Web Today is not implemented yet.
- The PR remains Draft and must not be merged before build/test validation.

- Web: added a Today tab/screen using the existing same-origin API client; it aggregates today's calendar events, active reminders/routines, follow-ups, goal next steps and check-ins, with explicit fire/cancel actions. Added Simplified Chinese translations and a one-day calendar query option.
- Web typecheck/tests/build have not been run; the screen is source-complete only.

- The Today attention section also includes the separate `waiting_followup` item from `/api/upcoming` (pending reply/confirmation), not only the followups array.
- Each platform now has an “Add reminder” shortcut that opens Chat with a reminder prompt prefilled; the actual reminder is still created through the existing assistant flow.
- Web Today tests cover aggregation, pending replies, reminder execution and the Chat capture shortcut. Android tests cover pending replies in addition to calendar/reminder/goal parsing and reminder actions; iOS decoding tests include pending-reply data.

- Calendar feed failures are surfaced separately on Android, iOS and Web so a partially available calendar is not silently presented as a complete agenda.
- Validation blocker: the current container cannot resolve `github.com` (a fresh shallow clone failed with DNS resolution error), so repository build/test commands cannot be run locally. The latest branch head has no recorded GitHub Actions `pull_request` or `push` workflow runs. Do not report these tests as passed.


## Consolidated implementation update (2026-12-26)

The earlier phase entries above are chronological snapshots. The following later work supersedes statements that Today or structured-memory editing was still missing at the time of those entries.

### Current Personal Agent source implementation

- **Navigation:** Android, iOS and Web now expose the Personal Agent destinations implemented so far: Chat, Today, Memory and Goals, with Web/Android/iOS task management available through Today. The original Feed, Ideas and Library capabilities remain separate rather than being relabelled.
- **Structured memory:** Android, iOS and Web use the shared authenticated structured-memory API when paired. The native clients support category grouping, source/time metadata, add/edit/forget, tidy preview/apply and undo/history; the local Markdown memory-file manager remains a separate fallback/entry point.
- **Standalone Tasks:** the server owns `tasks.db` and authenticated CRUD endpoints. Agent tools and all three clients support create, list, edit, complete, reopen and delete. Due date and priority are editable; Android/iOS use native date/time pickers, local-time labels and explicit-offset serialization, while Web uses a local `datetime-local` control. Due dates are metadata and do not schedule notifications.
- **Reminders:** the existing ReminderStore, scheduler, delivery outbox, push notification path and Upcoming APIs remain the single owner for scheduled notifications and scheduled agent work. No duplicate scheduler/store has been introduced.
- **Timezone boundary:** task deadlines round-trip with explicit device offsets. Web messages report the browser IANA timezone; Android/iOS native prompts use device timezone. The active conversation timezone is applied to relative-date reasoning and inherited by the reminder tool. Reminder records persist their IANA timezone and recurring schedules use it across DST. Legacy timezone-less reminders retain server-local behavior.
- Recurring reminders now store an explicit IANA timezone (for example `Asia/Shanghai` or `America/Los_Angeles`) when known; cadence calculation preserves that timezone and follows daylight-saving transitions. The agent must ask the user when the timezone is unknown rather than silently using the server timezone. Existing reminders without a timezone retain legacy server-local behavior until edited or recreated.
- **Intent guidance:** task and reminder tool descriptions and the system prompt distinguish ordinary checklist tasks/deadlines from explicit reminders and scheduled work. Chinese and English examples are included. The acceptance matrix is `docs/myagent/INTENT_ROUTING_ACCEPTANCE.md`.
- **Pairing/security:** mobile structured-memory and Today/Tasks requests use the dedicated app-server pairing credentials, not Cloud relay credentials. Android credential storage uses Android Keystore-backed encryption; iOS uses Keychain.
- **Backups:** `tasks.db` is included in data export/restore paths.

### Remaining release gates

- Python tests have been added for memory, Tasks, task APIs, reminder storage/tools and server scheduling, but they have not been executed in this environment.
- Web typecheck, unit tests and production build have not been executed.
- Android Gradle build, JVM/instrumentation tests, emulator and physical-device validation have not been executed.
- iOS Xcode build, XCTest, simulator and physical-device validation have not been executed.
- Microphone/speech, notification permissions, background/resume behavior and timezone handling require real-device validation on each supported platform.
- The current PR head has no GitHub Actions push or pull_request runs recorded. This does not establish a successful build.
- The PR remains a Draft and must not be merged until the release gates above are completed.

## Client timezone propagation

- Web chat sends the browser's IANA timezone with every REST or WebSocket message. The server validates it, applies it to the active conversation's agent context, and the reminders tool inherits it when a schedule is created without an explicit timezone argument.
- Android and iOS native agent prompts use the device timezone (TimeZone.getDefault().id / TimeZone.current.identifier) and explicitly instruct the agent to resolve relative dates, times, reminders, and recurring schedules in that timezone.
- The reminder record stores the selected IANA timezone, so future recurring executions do not depend on the device remaining online or on the server's timezone. The active chat's transient timezone context is refreshed on each Web message; after a restart the next message supplies it again.
- If no client timezone is available, the agent must not infer it from the server. It should ask before creating a recurring schedule.

## Cross-device freshness follow-up (2026-12-28)

- Android structured Memory and Today now reload immediately whenever their screens enter the foreground and then refresh every 60 seconds while the app remains resumed. The periodic loop is cancelled automatically when the screen is no longer resumed.
- iOS Today reloads its app-server snapshot when the app returns to the active scene, in addition to its existing initial load and pull-to-refresh behavior.
- These are bounded polling/foreground-refresh fallbacks, not a live push subscription. A change on another device may take up to 60 seconds to appear on an active Android screen; iOS Today refreshes on foreground entry or manual pull-to-refresh.
- The server-side memory add/edit/delete/tidy/restore paths were audited: each mutation path publishes `kind=memory`; tidy dry-runs do not mutate or publish. Reminder create/cancel/final delivery publish `kind=reminders`; task CRUD publishes `kind=tasks`. Goal check-in completion now also publishes `kind=goals`.
- Still unverified: Android/iOS compile and lifecycle behavior on actual devices, and end-to-end refresh timing across two paired clients. No build or test pass is claimed.
