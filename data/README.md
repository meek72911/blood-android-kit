# Android Data Services — Blood SDK module

Private implementation and reference integration for the SDK MVP. Experimental source, MIT; no automated release.

## Feature and evidence matrix

- App preferences: typed get/put/remove, private scoped store. SDK35 compilation + host limits tests.
- SQLite: private bounded key/value table, put/get/remove, cursor-key pagination, atomic upsert batch. Compiled; actual SQLite on Android remains untested.
- Connectivity: typed active network/internet capability, validation and metered status. Actual Android network-state reading untested.
- HTTPS: bounded GET, no redirects or arbitrary headers, platform TLS/hostname validation, no account access. Actual shared stream and cancellation guard host-tested; actual Android TLS/network not exercised.
- Downloads: private atomic cache download, bytes progress query, opaque UUID handle, bounded read chunks, explicit removal. Device behavior pending.
- Sharing: explicit foreground text chooser. UI and chooser pending.
- Notifications: permission-aware local channel/post/cancel; device delivery pending.
- Scheduling: one-shot nonpersisted Android JobScheduler local notification; idempotent cancellation, no arbitrary background execution. Actual OS scheduling pending.
- Typed Blood request/result interface; exact tests/check/lint logs are included.
- Host validation: request limits, malformed URL/IDs/UTF-16, bounded IO, 500 cancellation/commit races.

No network request, real user document, account, personal device or actual notification was used in verification. No production security certification. Preferences and SQLite store are **not encrypted**; do not store keys, credentials or sensitive identity records. Use a separately reviewed app-specific encrypted store backed by Android Keystore for those; the generic core SDK currently exposes only a synthetic authenticated key roundtrip, not a production secure record API.

## Build and host routing

Add data/ as a Blood workspace member and depend on android.data. Keep the workspace android.bridge package, not a second transport.

    ANDROID_JAR=/path/to/platforms/android-35/android.jar ./verify.sh
    # From parent Blood workspace:
    blood test data --engine vm
    blood check data
    blood lint data

Compile java/*.java into the Android host. Instantiate DataServices(Activity), route UTF-8 JSON requests as:

    if (dataServices.dispatch(op, json, result -> enqueueBoundedResult(result))) return;

The dispatch return indicates whether the module owns the opcode. Callback may arrive on worker or UI thread; host must bound result mailboxes, wake native UI, and generation-fence on lifecycle/destruction. Call cancelPending() on background/lock when required and close() on destroy (idempotent). Already committing writes or external chooser are not undoable; cancellation refusal is explicit. Caps: 16 active requests + 2 immediate cancellation/progress slots. Callers use unique request IDs for activity lifetime; 128 recent IDs fenced. Android result sizes fit the existing 524288-byte bridge maximum.

## Public protocol

Requests have requestId ASCII [A-Za-z0-9_-]{1,64}; max encoded request 4096 bytes. Results have requestId, kind, status, message, data. Status is ok, cancelled, denied, unavailable, invalid, error. android.data.decode checks expected request ID and Kind. Fixed data fields: found, value, keys, connected, validated, metered, httpCode, byteCount, bodyBase64, handle, accepted, networkPermission, notificationsAllowed, hasMore, rowCount. Errors omit exception details and user contents.

| Opcode | Blood method | Extra request arguments |
|---:|---|---|
| 200 | pref_get | key |
| 201 | pref_put | key, value |
| 202 | pref_remove | key |
| 203 | db_get | key |
| 204 | db_put | key, value |
| 205 | db_remove | key |
| 206 | db_keys | after, limit |
| 207 | db_batch | rows[{key,value}], 1–16 distinct keys |
| 208 | connectivity | none |
| 209 | https_get | url, timeoutMs, maxBytes |
| 210 | download | url, timeoutMs, maxBytes |
| 211 | progress | targetRequestId |
| 212 | share_text | title, value |
| 213 | notify | notificationId, title, value |
| 214 | notify_cancel | notificationId |
| 215 | schedule_notice | notificationId, title, value, delayMs |
| 216 | schedule_cancel | notificationId |
| 217 | cancel | targetRequestId |
| 218 | capabilities | none |
| 219 | download_read | handle, offset, maxBytes |
| 220 | download_remove | handle |

Limits: identifiers ASCII 1–64, data values <=2048 UTF-8 bytes, at most 128 preferences/10,000 DB records. Lists 1–100, use last key as next cursor when hasMore. Batch atomically upserts distinct keys; no raw SQL or database paths. Schema v1 refuses future upgrades until a real non-destructive migration is supplied.

Network: only HTTPS URLs <=2048 bytes, no user info or fragment. OS TLS/hostname verification remains intact; host must not override global validation defaults. App-global CookieHandler makes this isolated fetch service unavailable, avoiding inherited cookie sessions. GET body max 96KiB, download max 8MiB, timeout 1000–30000 ms with read timeout <=2 s and overall deadline checks. OS DNS/TLS may delay beyond nominal deadline. No redirects, arbitrary authentication, silent uploads or networking by default. Binary response returned in base64; android.data.body_bytes validates length and decodes. No body logs.

Cache: files remain app-private, max 32 files, random opaque UUID, no paths accepted. Download read max 8192 bytes at offset; explicit remove cleans completed handle. A process crash may leave private partial files which consume quota until normal cache cleanup. No guarantee of cross-restart cache retention, no resumable or external downloads yet. Cache is not encrypted.

Share only on an explicit user gesture, foreground Activity must have focus. Result indicates chooser launch, not sent/shared success. Notification post requires host permission flow and respects disabled channel. Schedule uses local user-visible alert only; do not put sensitive content in notification/job extras. Nonpersisted and approximate delay, may be deferred by OS; no guaranteed exact time. Schedule IDs 1–65535, reserved actual job namespace 0x424D0001–0x424DFFFF, refuse conflict with another service. Same ID replaces pending schedule. Cancellation only prevents pending work; use notify_cancel to retract already displayed notification.

## Optional manifest

Merge only required permissions from manifest/opt-in.xml, not all by default:
- INTERNET for HTTPS; ACCESS_NETWORK_STATE for connection probe; cleartext disabled.
- POST_NOTIFICATIONS with proper Android runtime permission flow on API33+ (core permission API).
- Nonexported LocalNotificationJob with BIND_JOB_SERVICE only when scheduling desired.
No broad storage/location/media privileges or background network service.

## Primary references

https://developer.android.com/reference/android/content/SharedPreferences
https://developer.android.com/reference/android/database/sqlite/SQLiteDatabase
https://developer.android.com/reference/android/app/job/JobScheduler
https://developer.android.com/develop/ui/compose/notifications/channels
https://developer.android.com/privacy-and-security/security-config
Original source; uses Android framework and existing Blood transport.
