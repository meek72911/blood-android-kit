# android.media.device (alpha)

A Blood-facing Android API module with a Java-only Android framework adapter.
It requires an Activity and the existing `android.bridge` transport. It is
not a standalone app and does not require a daemon, socket, new dependencies,
root, storage-all-files permission or internet. Android 11+ (API 30); compiled
against API 35. No physical device/emulator execution is claimed.

## Implemented operations

| Opcode | Blood API | Behavior |
|---|---|---|
| 100 | capabilities(id) | SDK version; display current/max reported mode in mHz; battery percent/status, thermal status; camera/audio/vibrator and sensor presence; API33 Photo Picker candidate |
| 101 | pick(id,mime) | Explicit user-facing scoped picker (image/*, video/*, audio/*); API33 Photo Picker for images/video; ACTION_OPEN_DOCUMENT fallback. Returns only opaque handle. |
| 102 | metadata(id,handle) | Media MIME, size, image width/height or audio/video duration and video dimensions/rotation using platform codecs. Unknown dimensions/duration/rotation are -1. |
| 103 | thumbnail(id,handle,edge) | Platform loadThumbnail (image/video); constrained 32–320 px JPEG reply, max 96 KiB raw / 128 KiB base64. No full-file decode fallback. Camera preview uses its bounded in-memory bytes. |
| 104 | camera_preview(id) | Launch system camera and return the explicitly captured **preview thumbnail only**, no persistent file or full-resolution capture. |
| 105 | haptic(id) | View.performHapticFeedback, respects system settings. |
| 106 | clipboard_write(id,text) | Explicit foreground small text write; API33+ marks sensitive. Never reads clipboard. |
| 107 | close_handle(id,handle) | Remove ephemeral selected handle; wipe in-memory camera preview. |
| 108 | cancel(id,target) | Cancel pending picker/codec request, fence stale results. |

No direct GPS/microphone/sensor-reading/camera-streaming/playback/full-size
capture or unrestricted file access. Capability presence is not a guarantee
a device provider or hardware works. Unsupported codecs/unknown size
return a bounded error, not fake results. Audio thumbnail is unsupported.

## Host wiring

The host Activity owns one service per Activity instance:

```java
MediaDeviceService media = new MediaDeviceService(this, bytes -> {
    // deliver to the existing bounded host queue and wake native frame.
    // Do not persist or log result contents (they may contain selected preview).
    mailbox.offer(bytes); // adapt to your mailbox method
});
```

Forward Activity lifecycle `onResume()`, `onPause()`, `onDestroy()` to the
service on the main thread. Forward `onActivityResult(requestCode,resultCode,
intent)` to `media.onActivityResult(...)` (true means consumed); reserve
request codes 0x4000..0x7ffe exclusively. Forward opcodes 100..108 through
`media.dispatch(op, utf8Payload)` before default unsupported handling;
returns false for unrecognized opcode or bounded dispatch queue overflow.
Host must serialize requests by ID and only initiate camera/picker/copy/haptic
from the user's explicit foreground action. Java responses arrive through
the provided sink on main thread. Mailbox must cap queued payloads and keep
request IDs unique; do not save or log sensitive response data.

No persisted URI grants or raw URI paths. Selected media handles are per
Activity instance, max 16, and must be closed; process death invalidates all.
Scoped result URI is accepted only with Android read grant. User-selected
photo-picker result can arrive before onResume; next operation must wait
until resumed. Camera thumbnail is limited to a returned 1024px input and
320px output. Android may return no thumbnail; explicit error. Close rejects
while worker is busy; cancel/timeout suppress stale callbacks. A single
worker stays occupied until platform decode/provider call returns, even
after cancellation (some vendor codecs cannot be force-interrupted).
Metadata requires known provider size + matching declared FD length, max
128 MiB; image dimensions read from at most the first 8 MiB of the asset.
Thumbnail requests use Android's provider thumbnail service rather than
reading the original file; provider failures are reported. Preview payload
contains user-selected image bytes: never log, transmit, or persist without
explicit user intent; host handles memory cleanup of returned events.

## Blood-facing result

All responses have `{requestId,kind,status,message,data}`. `decode(raw,id)`
rejects malformed data, wrong ID, invalid status/kind and overlarge preview.
Status follows common core taxonomy (ok/cancelled/denied/unavailable/
not_authenticated/invalid/error). Stable unavailable message codes include
busy, not_foreground, timeout, handle_limit_close_first, picker_or_camera_missing,
haptic_disabled_or_unavailable. A caller must track the expected request ID
and expected kind; cancellation target and cancellation acknowledgement have
different IDs. -1 numeric values mean unavailable/unknown, not zero.

Example Blood usage, from a foreground UI action:

```blood
// in a function that needs { android.bridge.Platform }
let accepted = android.media.device.pick("pick_01", "image/*")
// Poll using existing android.bridge.receive_result, then decode matching id.
// After .Ok/.Pick, keep only data.handle; request thumbnail or metadata with
// a NEW unique id; close_handle when finished.
```

In an integrated workspace, add media member and package dependency
`Dep { name: "android.media.device", allow_ffi: true }` alongside android.bridge.
Include the module's Java source in the host compilation. No permissions added
by default: ACTION_IMAGE_CAPTURE uses external camera, not CAMERA permission;
if host independently declares CAMERA and it is denied, capture may fail
with denied status. Clipboard no read/monitor. No background execution.

## Verification and sources

`compile-java.log` is Android SDK35 Java compiler evidence.
`java-tests.log` pure-JVM policy/checks, not Android runtime.
`blood-tests.log` VM typed result validation; check/lint logs included.
See tests; real-device checklist requires user-selected synthetic media:
open/cancel picker; select supported image/video/audio; metadata, thumbnail,
explicit camera preview, close/stale-handle rejection; orientation, no camera
app, denied provider, unknown-length cloud file, revoke access, timeout,
background and cancellation. Check memory and callback ordering on hardware.

Official APIs used:
- https://developer.android.com/reference/android/provider/MediaStore
- https://developer.android.com/training/data-storage/shared/photopicker
- https://developer.android.com/guide/components/intents-common
- https://developer.android.com/reference/android/content/ContentResolver#loadThumbnail(android.net.Uri,%20android.util.Size,%20android.os.CancellationSignal)
- https://developer.android.com/reference/android/media/MediaMetadataRetriever
- https://developer.android.com/reference/android/os/BatteryManager
- https://developer.android.com/reference/android/os/PowerManager
- https://developer.android.com/reference/android/hardware/SensorManager
- https://developer.android.com/reference/android/view/Display.Mode
- https://developer.android.com/develop/ui/views/touch-and-input/copy-paste

### Camera lifecycle patch (0.2.1-alpha)
A fenced explicit external picker/camera callback received before onResume can materialize one bounded temporary result and hold it in a one-slot queue until the Activity resumes unlocked. There are no raw Intents, Bitmaps, photo files or uploads retained by the diagnostic; the preview bytes are capped at 96KiB. Screen-off/lock, cancellation, timeout and destruction discard the slot and wipe bytes. Callback codes are never reused within the Activity. The resume deadline is 15 seconds after callback materialization. RESULT_OK with null data is now an explicit missing-preview error; actual cancellation stays cancelled. Some OEMs may omit the optional preview bitmap entirely; no fallback capture or storage permission is requested. Retest on real phone is pending.
