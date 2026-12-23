# Android SDK device-testing and profiling tools (developer CLI)

The command is an **internal developer tool**, not an Android app or phone test-console product. It is usable with Google Android SDK platform-tools. Python 3 standard library handles external ADB subprocesses and JSON parsing; the separate pure-Blood timing package implements reusable, deterministic nearest-rank and budget-miss statistics for Blood applications. The CLI's parser does not pretend to be Blood-native.

## Run locally

POSIX shell (Linux/macOS); Python module directly works where Python 3 and Android tools are installed. Pass `--sdk-root` before the subcommand, or use `ANDROID_SDK_ROOT` / `ANDROID_HOME`. `--adb /absolute/path/to/adb` and `--emulator /absolute/path/to/emulator` override discovery.

```sh
# No ADB server discovery/device action: compatibility only.
./testing/blood-android-test --sdk-root /path/to/android-sdk doctor
# Deterministic host fixtures only; no device.
./testing/blood-android-test selftest
# Discover using official ADB. May invoke the standard ADB service, not a new custom daemon.
./testing/blood-android-test --sdk-root /path/to/android-sdk devices
```

All commands produce JSON, schema `blood.android.device-test.v1`. Exit 0 is the specific command's success, 2 is blocked or unavailable/failure (including no devices), and 3 is a partial profile. "ok" is never a physical UI pass; see each result's scope. Doctor can detect ADB/emulator/KVM availability but never launches an emulator. The current cloud probe has no platform-tools ADB or emulator executable and no /dev/kvm. Actual device execution is therefore not demonstrated.

## Approved test-device commands (manual developer invocation only)

**Use a dedicated disposable emulator or test phone with synthetic files.** Do not apply commands to a personal/production app or test device without permission. List devices first, review the selected serial, and repeat that exact serial in `--confirm-device`. Even when one device is present, no serial is inferred. Every device operation rechecks the ADB table. Offline, unauthorized, ambiguous, denied, invalid, missing and malformed ADB states fail safely. There is no connection/authorization bypass, no `adb root`, no `-S` forced stop, no data clear, no downgrade, no uninstall, no log reset and no system settings change. Local apk check is format/size only; separately verify the intended signer/package with Android build-tools before installation.

```sh
# Replace SERIAL and package/activity with your actual dedicated test targets.
SERIAL=emulator-5554
./testing/blood-android-test install --serial "$SERIAL" --confirm-device "$SERIAL" --apk ./test.apk
./testing/blood-android-test run --serial "$SERIAL" --confirm-device "$SERIAL" --package local.example.test --activity .Main
# Requires an already installed real instrumentation test package and runner.
./testing/blood-android-test instrument --serial "$SERIAL" --confirm-device "$SERIAL" --package local.example.test.androidtest --activity androidx.test.runner.AndroidJUnitRunner
# Read only PID-scoped crash markers, not raw device logs.
./testing/blood-android-test logcat --serial "$SERIAL" --confirm-device "$SERIAL" --package local.example.test --lines 500
# Read recent app metrics; no launch required.
./testing/blood-android-test profile --serial "$SERIAL" --confirm-device "$SERIAL" --package local.example.test --apk ./test.apk
# Optional explicit Activity startup measurements (no force stop; launch states grouped).
./testing/blood-android-test profile --serial "$SERIAL" --confirm-device "$SERIAL" --package local.example.test --activity .Main --runs 3 --apk ./test.apk
# Optional fallback frame budget only if you know the device's active refresh rate.
./testing/blood-android-test profile --serial "$SERIAL" --confirm-device "$SERIAL" --package local.example.test --refresh-hz 120
```

`run` verifies that Android's activity manager reports an OK launch and valid timing. `instrument` requires a real runner and nonzero passing test count plus Android success code; a missing runner, crash, zero tests, missing output or timeout is not a pass. `logcat` counts only crash markers for exactly one resolved PID in a bounded snapshot; it does not store or print raw log lines, and zero markers do not prove no crash occurred.

The tools do not hold a connection to a phone or start a custom daemon. They call official ADB per command. Timeout bounds: version/discovery 5–8 seconds, launch/gfx/memory 20 seconds, CPU 15 seconds, install/instrumentation 60 seconds, logs 10 seconds; each stdout and stderr buffer is capped at 2 MiB. Profile runs at most five starts plus three stats queries. An OS process group is isolated on POSIX; timeout/output overflow ends only the invoked process group.

## Report schema and interpretation

- **Startup**: `am start -W` TotalTime and WaitTime; group COLD/WARM/HOT/UNKNOWN separately when Android reports state. No cold-start assumptions or automatic app force stop. p50/p95/p99 use nearest rank. Small samples are illustrative, not a statistical benchmark.
- **Frames**: `dumpsys gfxinfo PACKAGE framestats`. Completed valid frame duration is FrameCompleted − IntendedVsync. Exclude flag-marked, invalid, negative/zero and extreme-sentinel durations. Report p50/p95/p99/max, sample count, and separately budget misses using actual FrameDeadline, otherwise FrameInterval, otherwise user-provided refresh budget. **No default 60Hz assumption.** Android's aggregate Total frames/Janky frames is reported separately when present. The tool does not reset counters; recent historical frames may be included.
- **RAM**: `dumpsys meminfo PACKAGE` PSS/RSS in kB, main and exact package subprocesses. Point-in-time sample, not peak, not total device RAM.
- **CPU**: `dumpsys cpuinfo` exact package or package subprocess lines; sum reported process percentages, do not normalize or assume single-core semantics. Snapshot, not power/battery usage.
- **APK size**: bytes of supplied local APK only, not installed size or memory.
- **Missing data**: explicit unavailable/partial status and JSON null for unavailable numeric facts. No false zero or "physical pass". See `tests/fixture-profile.json` (synthetic example only) and `tests/cloud-doctor.json` (actual compatibility probe).

Perfetto is optional future tooling; this MVP does not collect traces, which can contain private device state. For a controlled comparison with permission, use official Android Macrobenchmark/Perfetto, fixed test task, same device/refresh/thermal conditions and enough warm-up and samples. No claims of real display FPS or app performance are made based on these fixtures.

## Pure Blood timing API

`testing/blood/timing.blood` exports `percentile_sorted`, `summarize_sorted` and `budget_misses`. Inputs are bounded sorted integer nanoseconds and caller-supplied per-frame budgets; empty/missing/unsorted/invalid input returns None. This does not collect Android metrics itself.

```sh
cd testing/blood
blood test --release
blood check
blood lint
```

Both Python fixture tests and Blood timing tests are host-only. Use a disposable phone/emulator for physical verification.

## Physical smoke checklist (not performed in cloud)

1. Verify test APK package/version/certificate/ABI first. Confirm dedicated device serial and ADB authorization.
2. Install test APK without uninstall/clear. Launch via exact activity; inspect screen manually. Rotate, resize, increase font scale and exercise navigation with synthetic data only.
3. Test document picker grant, cancel/back and permission rejection; verify no private docs or raw credentials in logs.
4. Test credential/biometric success, cancellation, background, and lock lifecycle. Reject any silent fail-open. Test speaker/camera/location only in explicit dummy scenario where implemented and permission authorized.
5. Test known fixtures for platform bridge results, timeouts, missing providers, key roundtrip with synthetic bytes, and cancel/duplicate callbacks.
6. Exercise scrolling/animation for a repeatable duration. Collect a profile before/after the same scenario; record actual display mode/refresh, OS/device class, battery/thermal conditions, app version and configuration. Avoid claiming 120 FPS from panel specs alone.
7. Confirm no app crash markers using package-scoped log snapshot, then manually verify actual UI and functionality. Run real installed instrumentation tests if available; fixture-only tests are not substitutes.

## Official Android references

- Android Debug Bridge: https://developer.android.com/tools/adb
- dumpsys (gfxinfo, framestats, meminfo): https://developer.android.com/tools/dumpsys
- Emulator hardware acceleration: https://developer.android.com/studio/run/emulator-acceleration
- Android Macrobenchmark overview: https://developer.android.com/topic/performance/benchmarking/macrobenchmark-overview
