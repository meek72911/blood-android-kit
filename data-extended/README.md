# Data/network acceptance lane 135–144 (alpha)
Experimental source only, not a production or security certification.

## Diagnostic integration
Copy `java/{DataExtendedPolicy,DataExtended,ExtendedRecords,ExtendedPlatform}.java` and `diagnostic/DataLane.java` into the diagnostic source set. Use the shared `LaneResult` interface from the diagnostic host (not tests/LaneResult.java). Construct `DataLane(Activity).run(LaneResult)`. Rows and done are posted to the main thread. No new manifest components or permissions; never invokes network, upload, camera, cloud account or picker automatically. Use only synthetic fixtures.

## Optional API
`DataExtended` exposes bounded HTTPS GET retry (408,429,502,503,504 only), scoped in-memory bearer credential (exact scheme/host/port, never follows redirects), and WSS single binary exchange (OS TLS hostname verification, no fragmentation/extensions). Resume requires caller's prefix, strong ETag, 206 Content-Range, final suffix length and full-object SHA256 digest. Upload consumes one exact-endpoint/content grant; app must enforce its actual user consent with foreground screen and UI confirmation before issuing it. No retry of uploads. No token issuer/OAuth, durable token store, or automatic cloud connection. DNS/socket/TLS/write latency can outrun requested limits; not production hardened; no external fixture confirmed. Never configure insecure global TLS trust.

`ExtendedPlatform` adds same-UID typed Binder echo (not an exported or cross-app service), JobInfo constraints constructor (not schedule/run/restart), and scoped Android SAF picker + read/explicit freshly-created write with byte cap; callers responsible for confirming user action and URI provenance. No cloud-specific API, account access, offline cache or guaranteed sync; provider I/O may leave partial writes and may not honor an app time limit.

`ExtendedRecords` is a small app-private AES/GCM record file in noBackupFilesDir, fresh OS Keystore key and encryption nonce, AAD binds record+version. App-controlled opaque UUID scope; one serialized owner only. Rotate writes new key+encrypted data atomically, then deletes old key; interruption may leave orphan old/new alias, no crash recovery/stable antirollback guarantee. Revoke destroys all scoped aliases and removes file. Nonexportable app-only key not auth-per-use; **not prior sample application production security, no biometric/PIN binding, no export or restore, no forensic secure delete**. Don't use with real identity files without independent review.

Optional `ExtendedBridge` and `blood/extended.blood` provide typed request codes 221–227 (WSS binary, GET retry, resume, record create/read/rotate/revoke). Host must explicitly wire dispatch, lifecycle pause/close, and request fence. This adapter is deliberately **not** part of automatic diagnostic or release routing: in-flight network may finish after UI pause/discard, and record access must be authorized by app. Stable record UUID must be retained by caller; results may be canceled while durable operation occurred. JSON mailbox must be kept private. Auth/upload/IPC/SAF/Job APIs are direct Java building blocks, not yet Blood bridge opcodes. Source package `android.data.extended` use `android.bridge` dependency from SDK. No automated publishing.

## Status table
| Row | Implemented scope | Auto diagnostic |
|--|--|--|
|135|WSS TLS one binary exchange + frame fixtures|SKIP external endpoint|
|136|Bounded GET retry/backoff rules|SKIP live fixture|
|137|Scoped ephemeral bearer lifecycle|SKIP remote auth|
|138|Strong validation + hash-bound resume|SKIP interrupted live fixture|
|139|Exact destination/content one-use grant, POST implementation|SKIP explicit approval and synthetic endpoint|
|140|Same-UID Binder echo |SKIP independent app/caller (local fixture runs)|
|141|JobInfo nonpersistent constraints|SKIP scheduling/restart|
|142|Scoped SAF read/write building blocks|SKIP provider selection|
|143|OS Keystore private AES-GCM record/tamper fixture|Eligible PASS only on actual device success|
|144|Rotate/revoke/tamper fixture|SKIP missing restore/recovery|

Prior Java SDK35 compile and 542 host checks confirmed; no live Android, TLS, provider, credential, job, or upload tests. Inspect logs for final checks; native Blood test unavailable if clang missing, VM separate.

Primary references: RFC 6455 (https://www.rfc-editor.org/rfc/rfc6455), Android SSLParameters, Android Keystore KeyGenParameterSpec, JobInfo.Builder, Android Storage Access Framework official docs. No third-party code copied.
