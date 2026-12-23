# android.core — Android platform P0 module for Blood (experimental)

This module extends the existing android.bridge alpha with typed SDK contracts and a composition-ready Android platform adapter. It contains no prior sample application business logic, user documents, app root access or signing secrets. It is not an official upstream or stable release.

## Layout and integration
- core.blood: typed Blood client. Depends on sibling android.bridge; copy the core package and include it as a workspace member alongside bridge.
- android/java/local/family/vault/nativebridge/CoreServices.java: compose with an Android Activity. CoreActivity.java is an optional minimal NativeActivity wrapper. The legacy namespace is retained for alpha compatibility; package/manifest names for the consuming app may be separate. No AndroidX dependency.
- Reusable pure services: CoreContract, RequestFence, ScopedHandles, StreamBudget, CoreMailbox. Android services: CoreSaf, ProviderStream, Presence, AuthenticatedKey and SessionWindow. Prior alpha helpers included for integration.
- Construct CoreServices(Activity) on the main thread. Forward onResume/onPause/onStop/onDestroy, onConfigurationChanged(Configuration), onActivityResult(int,int,Intent) and onRequestPermissionsResult(int,String[],int[]). Both result methods return whether the callback is owned. Request codes 7101–8100 (picker/permission) and 8201–9200 (credential fallback), never reused in an Activity instance.
- JNI bridge still exposes request(int,byte[]) and poll(). CoreServices methods post asynchronously to Activity main Handler and can be called through the existing bounded C/JNI bridge. Only user-initiated requests. Caller consumes every response, enforces unique request IDs, correlates with typed decoder and checks instanceId/epoch. No built-in wake native symbol; integrated host may wake its own scheduler or poll only when pending.
- No automatic permission prompts or provider access. Host must declare only needed permissions. Min API 30, compile SDK35. Permission checks may report unsupported (notifications API<33), not declared, granted or denied. A denied status does not mean "permanently denied"; shouldShowRationale is OS advisory only.

## Core operation schema

Every request is UTF-8 JSON with unique requestId (1–64 ASCII letters/digits/_/-), max 4096 bytes. One active operation; probe/check/cancel can be immediate. Every response has requestId, kind, status, message, data. Status: ok, cancelled, denied, unavailable, not_authenticated, invalid, error. Data contains canonical fields even if empty: displayName,mime,size,handle,canAuthenticate,canPick,canKey,keyRoundtrip,sha256,byteCount,instanceId,epoch,configurationEpoch,sdk,resumed,authenticated,permission,granted,declared,shouldShowRationale,items,stream,base64,eof. Decode with android.core.decode(payload, expected_id).

| Op | Request fields beyond requestId | Result kind; behavior |
|---|---|---|
| 1 | none | capabilities; declarations, not runtime probe |
| 2 | none | presence; OS strong biometric or device credential |
| 4 | none | crypto; authenticated synthetic AES key round-trip only |
| 5 | targetRequestId | cancel; only matching currently active operation |
| 11 | none | lifecycle; instance, epoch, orientation configuration epoch, API level, foreground/session state |
| 12 | permission | permission; camera/microphone/notifications allowlist |
| 13 | permission | permission; explicit OS request if declared, supported & not already granted |
| 14 | mime,multiple | document; ACTION_OPEN_DOCUMENT one or up to 16 selections |
| 15 | mime,displayName | document; ACTION_CREATE_DOCUMENT fresh write destination |
| 16 | writable | folder; ACTION_OPEN_DOCUMENT_TREE, user-chosen scoped folder |
| 17 | handle | folder; direct children (max 32, reject over bound rather than silent truncation) |
| 18 | handle | handle; release selected opaque handle + descendants (requires streams closed) |
| 19 | handle,mime,displayName | document; create new child in explicitly granted writable folder |
| 20 | handle | stream; open read-only forward stream |
| 21 | stream,bytes | stream; Base64 read chunk max 32 KiB, byteCount cumulative, eof only observed EOF |
| 22 | handle | stream; fresh created file write only, one opening attempt |
| 23 | stream,base64 | stream; canonical Base64 write chunk <= 2048 decoded bytes, cumulative byteCount |
| 24 | stream | stream; explicit close, flush/close status and total bytes; no cloud upload proof |

Items array: {handle,displayName,mime,size,folder,writable}. Display names are provider metadata sanitized and bounded; size 0 can mean unknown or empty. Folder and file selection return arrays (single selection also copies the sole item's handle/name/mime/size to data). No raw URI, filesystem path, detached file descriptor or key escapes to Blood. Input/output byte chunks are only from/to user-selected scoped content; caller owns and should wipe private buffers, Base64, events and previous metadata. Do not log these bytes or names. No persistable grant is taken. Explicit close releases local handle records; Android manages original temporary OS grants.

Limits: 64 handles, 16 multi-selection results, 32 direct children, 2 active streams, 8 MiB per stream. Additional read beyond cap checks EOF; never silently truncate. Created destination writes are one-use, and cancel/failure may leave a partial provider file. Never claim provider write complete before explicit close returns OK; even that is NOT proof Google Drive upload finished. Existing read handles cannot open write streams. Folder creation can create external content; require explicit user intent and user-selected writable tree; this SDK never deletes, overwrites existing read handles or uploads automatically.

## Lifecycle, cancellation and key boundaries
Each Activity instance has random instanceId and monotonic epoch. Ordinary onStop, screen-off or onDestroy invalidates all handles/streams/pending work; rotation handled via configurationEpoch if Activity retained, otherwise a new instance and no recovered handles. A genuine outstanding system picker/permission/presence activity can temporarily hide the app with grace; no operation runs in background. Result callbacks use unique request codes and epoch fences, stale or unmatched callbacks ignored. Provider open/read/write work is bounded and off main. Cancellation signals provider and closes active descriptor asynchronously, cannot undo provider writes already completed. A blocked provider may retain a worker; at most two workers, further tasks fail rather than creating unbounded threads. Queue overflow emits lifecycle error/new epoch and invalidates resources instead of silent terminal-event eviction. Consumers must drop all pending requests/handles on new epoch or instance (including unsolicited cancellation/error), and observe foreground state; no durable token or background sync.

Auth-bound AndroidKeyStore AES-256-GCM key remains non-exportable; only a known synthetic round-trip is exposed (no general encryption/decryption/key APIs, no Blood crypto). Host business logic and private storage models remain outside core. Strong authentication may be unavailable; no bypass. The permission service does not imply a particular app is entitled to camera/microphone/photos.

## Verification and device-required
Host checks cover pure argument bounds, permission allowlist, request fence, scoped handle lifecycle, write single-use, recursive close, stream budget, and mailbox overflow. Blood VM typed decoder and argument validation plus check/lint. Android compile validates signatures, not physical Android behavior. Need actual dummy-file Android tests: permission denial/cancel/API unsupported/rotation/recreation, multi/document/create/tree provider results and tree child access, provider failure/close, partial writes, unknown sizes, cap/EOF, cancellation races, process restart and stale handles, genuine Keystore presence/round-trip, no private-file logs. No actual user files/account/device or network were touched.

Official platform references:
- https://developer.android.com/training/data-storage/shared/documents-files
- https://developer.android.com/training/permissions/requesting
- https://developer.android.com/reference/android/provider/DocumentsContract
- https://developer.android.com/privacy-and-security/keystore
- https://developer.android.com/training/sign-in/biometric-auth

Original adapter implementation using documented Android APIs; no Rune source copied. Existing Blood transport is inherited from our alpha and external Anomaly Blood remains MIT per its license. Distribution/license review is separate; no public publication or upstream PR.
