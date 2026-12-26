# Personal Agent memory contract

**Status:** implemented server contract; client parity is in progress.  
**Source of truth:** `nanomuse/memory/store.py`, `nanomuse/server/api.py`, and `web/src/types.ts`.

## Product rule

Web, Android and iOS must not silently present different storage models as the same Memory experience. The shared product-level Memory is the server's structured memory store. Markdown files (`GLOBAL.md`, `USER.md`, dated notes) remain a separate file-management surface until a deliberate migration or adapter is implemented.

## Canonical item

The current server returns one object per memory:

| Field | Type | Meaning |
|---|---|---|
| `id` | string | Stable memory identifier; use for forget operations. |
| `content` | string | The remembered fact or instruction. |
| `category` | string | Current category key. Existing UI keys include `profile`, `preference`, `people`, `routine`, `constraint`, and `general`; `approval_feedback` may also appear. Clients must tolerate unknown future values. |
| `created_at` | ISO-8601 string | Creation time. |
| `source` | string | Origin label; `user` means explicitly added by the user. Clients must display unknown values safely. |
| `updated_at` | string | ISO-8601 when rewritten or merged; currently an empty string for a never-updated item. |

## Change history

A change record has `id`, `at`, `action`, `before` (array of canonical items), `after` (canonical item or null), `reason`, and `restored`. Current actions are `merge`, `rewrite`, `drop`, and `forget`. A client must not assume this list is closed.

## Endpoints

All endpoints use the existing authenticated API and bearer token:

- `GET /api/memory` → canonical item array.
- `POST /api/memory` with `{ "content": string, "category": string }` → created canonical item. Empty content is rejected by the store.
- `PATCH /api/memory/{id}` with either or both of `content` and `category` → updated canonical item. Empty patches are rejected; edits preserve the item ID and creation time, update `updated_at`, and create an undoable `rewrite` history entry.
- `DELETE /api/memory/{id}` → `{ "ok": true }`; missing IDs return 404. Forget is logged and can be undone.
- `GET /api/memory/changes?limit=30` → newest-first change records; limit is 1–200.
- `POST /api/memory/changes/{id}/restore` → restored change record; missing IDs return 404.
- `POST /api/memory/tidy?dry_run=1` → preview a tidy-up; `POST /api/memory/tidy` applies one pass and returns a `TidyReport`.

## Client responsibilities

1. Treat the server API as the structured-memory source of truth when connected.
2. Group by category, but preserve and render unknown categories rather than dropping them.
3. Show source and timestamps when available; do not turn inferred content into confirmed facts.
4. Ask for confirmation before forget; refresh the change history after mutations so Undo is available.
5. Only offer Undo for changes not already restored.
6. Keep secrets and sensitive-trait inference out of memory.
7. Clearly label native Markdown file management as a separate capability; do not merge file names or file previews into structured facts.

## Current platform gap

- Web already consumes the structured endpoints and the `MemoryItem` / `MemoryChange` types.
- Web consumes list, add, edit, forget, tidy-up, change-history, and restore endpoints.
- Android consumes list, add, edit, forget, preview/apply tidy-up, change-history, and restore endpoints when a Python app-server pairing is configured. Without a pairing, it continues to expose the separately labelled local Markdown file manager.
- iOS consumes the same structured operations when paired, using a separate Keychain-backed app-server pairing. Without a pairing, the Memory screen offers the existing local Markdown file manager as a separate destination.

The native create/edit/tidy controls and server PATCH endpoint are implemented in source but have not been build- or device-validated. Cross-platform runtime parity is not yet verified.


## Connectivity and authentication boundary

The structured endpoints above belong to the Python app server started by `nanomuse serve` (default `http://127.0.0.1:8787`). For another device on the same network, the server must be deliberately exposed on the LAN (for example, `nanomuse serve --host 0.0.0.0`) and the client must send `Authorization: Bearer <server token>`. The server's token is distinct from the nanoMuse Cloud relay's `nm_…` provider key. The default app server is plain HTTP; do not send its bearer token over an untrusted/public network. Remote use needs a trusted VPN or a properly configured HTTPS reverse proxy.

The native Android and iOS `NanoMuseCloud` clients authenticate to the Cloud relay's `/v1/…` endpoints. That relay is not the Python app server and does not expose these `/api/memory` routes. Reusing the Cloud relay base URL or its provider key for structured-memory requests would therefore be incorrect.

Both native clients now have an explicit pairing path for the Python app server URL and its separate bearer token. Android stores the token with Android Keystore-backed encryption; iOS stores the pairing in a device-only Keychain item. Both verify the unauthenticated health endpoint and authenticated state endpoint before saving. Both reject plain HTTP for non-private hosts and avoid following redirects with credentials. Do not silently send personal memory to the LLM relay or assume the two tokens are interchangeable.
