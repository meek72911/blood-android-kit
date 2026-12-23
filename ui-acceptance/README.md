# Native Blood UI template (checks 101–112)

Standalone native Blood `ui.Scene` and `ui.android.Surface` example with a small Java NativeActivity adapter. No prior sample application state, no disk/network/personal data, no permissions. Java supplies Android window-insets/configuration and explicit dialog/toast/error feedback; all visible primary layout, state, touch counter, field, compact/wide layout, navigation, theme, and animation are Blood. UI rendering uses the pinned upstream Vulkan C23 host. Vendor source retained with MIT license; template patch is local, no upstream publication.

## Build and integrate
Use released Blood v0.0.19 (#5e13f0cd) with matching std-store; Android NDK r27c + SDK35. Source lock pins Anomaly package commit 2d107f137191b2c89b36998034017627a48fbf34. Use Linux x86_64 host. Export `BLOOD`, `ANDROID_NDK_HOME`. In this directory:

```sh
export BLOOD_CC="$PWD/cc-intrinsic-repair.py" BLOOD_DAEMON=0 BLOOD_JOBS=1
"$BLOOD" pkg fetch
"$BLOOD" test --engine vm model.blood
"$BLOOD" test --engine vm scene_tests.blood
"$BLOOD" check
"$BLOOD" build android.ui.template.main --target android-arm64 --emit cdylib -o libblooduiaccept.so
```

Compiler workaround repairs only missing LLVM funnel-shift declarations in temporary IR (no compiler changes). Include library uncompressed as lib/arm64-v8a/libblooduiaccept.so, 16 KiB align and sign correctly. Add platform/UiTemplateActivity.java and platform/UiLane.java to diagnostic APK (LaneResult interface supplied by harness) and manifest-fragment.xml Activity entry. User initiates navigation through an explicit diagnostic button invoking `new UiLane(activity).openTemplate()`. Do not auto-launch on batch test. Native contracts JNI method loads the same library without starting the NativeActivity. If build is blocked do not ship template as usable, report native row skipped.

## Exact scope
| ID | Implemented evidence scope | Beyond host / physical acceptance |
|--|--|--|
|101|Native UI template / JNI host; primary UI Blood|launch and observe pixels|
|102|Touch counter, scroll view, hit tests in reusable Blood scene|tap/outside/scroll on phone; multi-touch not claimed|
|103|Blood field with 128-byte bound, native keyboard request lifecycle|Pinned v0.0.19 NativeActivity host maps only navigation keys; general IME text-commit integration missing. Test cannot pass until extended.|
|104|Safe padding uses system bars, cutout and IME; compact/wide based on usable width; clamp malformed inputs|rotation and edge-to-edge visual check|
|105|Escape/Back reducer and native host key path|Pinned release host does not deliver system Back as scene Escape. On-screen back works by model; system/predictive Back incomplete.|
|106|System theme, manual cycle, clamped Android font-scale factor|dark/light system switch, large text/readability|
|107|Scene semantic descriptors but Android `blood_ui_a11y_update` is an upstream no-op|Android screen-reader provider and focus order NOT IMPLEMENTED|
|108|Blood focus and keyboard actions (Tab/Enter/arrow)|physical switch-access integration not implemented, test keyboard separately|
|109|Explicit native confirmation/cancel, toast, renderer error message|user observes Android dialog/feedback and result|
|110|Upstream Vulkan surface create/resize/destroy and Choreographer|repeat rotation/background/resume on device|
|111|Renderer-init failure Android message and safe return|alternate shader/software renderer NOT IMPLEMENTED|
|112|Spring transition; reduced motion via system animator duration preference|actual dropped frames and pacing under defined load not verified|

No acceptance row goes PASS solely on model tests. `UiLane` logs runtime pure validation mask plus bounded device capabilities only. It emits SKIP for manual/device conditions and NOT_IMPLEMENTED for absent support; rows 107/111 cannot pass as they stand. Screen-reader semantics are not Android TalkBack integration. Nominal frame rate is not achieved render FPS. JNI field buffer is synthetic text only, snapshot returns zero. This is a developer sample, not production-ready.

Manual proof: Tap count; scroll past sample rows; attempt to type 'hello' and dismiss keyboard (known host gap); rotate; open Details and use Back; cycle theme and change system font scaling; show Android dialog confirm/cancel and toast; animate with motion on/off; background/resume; observe frame stability. No test uploads, no personal documents.

## Current verification evidence
- Official package receipt fetch: eight verified pinned dependencies.
- C syntax gate: Android NDK r27c AArch64 compiler passed (empty log means exit zero).
- Java adapter and harness class: SDK35 javac passed (obsolete Java8 target warnings only).
- Blood model VM: one test group passed (five checks), a transitive headless scene test refused because native host effects required. Do not count refused as pass.
- Blood whole-template type check: passed.
- Native cross-link: see verify/build.log and elf.log only if generated.
