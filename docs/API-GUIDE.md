# Consume the Android Kit from a Blood app

This is an alpha source integration, not a package-manager-published dependency or Android Gradle plugin. First prove the minimal JNI scaffold and independent consumer test in [Getting started](GETTING-STARTED.md). Use exactly one shared bridge and only the modules needed.

## Blood workspace and package

Copy relevant package directories into your own workspace, preserving manifests and C bridge. Example layout:

```text
my-workspace/
  workspace.blood
  bridge/
  core/
  media/
  data/
  host/blood/
  app/
    package.blood
    main.blood
    AndroidManifest.xml
    android-build.json
    platform/
```

```blood
Workspace { members: ["bridge", "core", "media", "data", "host/blood", "app"] }
```

For the app's manifest, declare modules actually used:

```blood
Package {
    name: "my_app"
    entry: "my_app.main"
    deps: [
        Dep { name: "android.bridge", allow_ffi: true },
        Dep { name: "android.core", allow_ffi: true },
        Dep { name: "android.media.device", allow_ffi: true },
        Dep { name: "android.data", allow_ffi: true },
        Dep { name: "android.integration", allow_ffi: true }
    ]
}
```

This illustrates dependency declarations, not a complete NativeActivity app. Your app still needs its own native entry, C host and FFI policy. The tested Hello scaffold has a standalone JNI entry; ui-acceptance demonstrates a Blood render host; native-route-proof is a separate typed JNI route test. These are not interchangeable build folders.

To compile an Android host:

1. Include bridge/bridge.c once through the Blood dependency. Select needed Java adapters from core/android/java/, media/java/, data/java/ and host/src/ in your app's Java compilation. The simple CLI accepts flat platform/*.java; flatten selected sources retaining Java package declarations. Never compile duplicate helper classes from diagnostic/experimental/older alpha examples.
2. Use dev.blood.android.integration.IntegratedActivity or a correctly scoped subclass when opting into the combined host. Declare your app's Activity and matching android.app.lib_name metadata in its manifest. Add only needed permissions/components. Forward Activity lifecycle and activity/permission callbacks to the host.
3. Bind the native bridge with `blood_bridge_bind(activity)` on NativeActivity creation and `blood_bridge_unbind(activity)` on destroy. Link the appropriate C bridge with the library. No raw handles or native pointers should be accepted from untrusted inputs.
4. Use android.bridge.Platform within your Blood event loop on resumed Activity main thread. Request frames while pending. The combined host has no automatic native-wake callback.

Read [host integration](../host/README.md), [core](../core/README.md), [media](../media/README.md) and [data](../data/README.md) for exact signatures. Combined Java/D8 and narrower native-route evidence is not proof of full all-module NativeActivity lifecycle.

## Request and reply model

A request uses a unique ASCII ID (letters, digits, underscore or hyphen, 1–64 bytes), bounded 4 KiB UTF-8 JSON. A result is at most 512 KiB with matching ID, kind, status and typed data. The integrated host allows one primary operation at a time with bounded auxiliary progress/cancel. IDs never recycle during Activity lifetime (host cap 8192).

**True request return means dispatch, not success.** Poll with android.bridge.receive_result using an app-owned 512 KiB buffer. Idle means no event; negative/oversize means transport failure. Decode only returned bytes as UTF-8, first android.integration.decode_error(raw,expected_id), then module decoder and expected result kind. Wipe response buffers and never log private bytes. Always track pending ID, operation, status, deadline, Activity instance and epoch. Discard scoped handles/state on actual invalidation. Cancel/recover explicitly; no automatic unsafe retries. A timed-out write may already have side effects.

Example from the real independent synthetic consumer:

```blood
pub fn Catalog.request_lifecycle(mut c: Catalog, id: str) -> bool needs { android.bridge.Platform } {
    if c.stage != .None { return false }
    if !android.core.lifecycle(id) { return false }
    c.pending_id = id.clone()
    c.stage = .Core
    true
}
```

The surrounding model and tests are in [release-acceptance/consumer/consumer.blood](../release-acceptance/consumer/consumer.blood). Exact typed result handling appears there and in [core/example.blood](../core/example.blood); these use synthetic inputs and do not implement full app-specific authorization or all lifecycle recovery.

## Example actions

| Explicit foreground action | Current Blood wrapper(s) | Result handling |
|---|---|---|
| Inspect lifecycle | android.core.lifecycle(id) | android.core.decode(raw,id); require .Lifecycle and valid instance/epoch |
| Choose a document | android.core.pick_open(id,"*/*",false) | Matching .Document result and opaque scoped handle; no raw path |
| Read selected file | android.core.open_read(id,handle), read_chunk(id,stream,4096), close_stream(id,stream) | Unique IDs; stop on observed EOF or error; close stream and release handle |
| Thumbnail | android.media.device.pick(id,"image/*"), thumbnail(new_id,handle,160), close_handle(new_id,handle) | Match kind/status and bounded returned bytes; no logging |
| Non-sensitive preference | android.data.pref_get(id,"catalog_theme") | android.data.decode(raw,id,.PrefGet); match .Ok and found |
| Device capability query | android.media.device.capabilities(id) | Capability flags are not proof hardware/codec works |
| Bounded HTTPS GET | android.data.https_get(id,url,timeout_ms,max_bytes) | Explicit app policy and permission; match typed result; no TLS/auth bypass |

Every id/new_id must be new. These are actual typed interfaces, not a complete app. Operation maps and result shapes live in module docs.

Key limits:
- Core: 64 opaque scoped handles, 16 picks, 32 direct children, 2 streams, 8 MiB per stream. Read chunk up to 32 KiB; write up to 2048 decoded bytes. No persistent URI grants. Failed writes may leave partial provider content; successful close is not proof of cloud upload.
- Media: scoped selection; image/video thumbnails 32–320 px and bounded JPEG. External camera returns preview thumbnail, not full capture. Synthetic audio/codec/device fixtures are limited test paths.
- Data: unencrypted private preferences/SQLite KV; bounded GET using Android TLS, no arbitrary auth headers or redirects. Download cache app-private and unencrypted. Sharing indicates chooser launch, not send success. Notification scheduling is approximate, not general background work.
- Host: saturated requests may yield no response. Honor deadlines; do not auto-retry ambiguous side effects or bypass provider permission/authentication errors.

## Optional modules

The default host covers core/media/data. data-extended, media-scoped-experimental and native UI template have separate integration instructions. Do not mix duplicate android.media.device package variants. Optional extended record/network helpers are experimental with separate authorization, lifecycle and security requirements; don't use them for sensitive identity records.

A separately developed UI-host follow-up, if included as optional candidate source, adds native text commit/Back routing and Android semantic projection with bounded JNI and per-connection IME generation fencing. It is **not** proven baseline behavior or a device-verified TalkBack/IME library. Alternative shader/software renderer and predictive Back remain outside current acceptance.
