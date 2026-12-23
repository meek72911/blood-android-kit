# Blood Android acceptance toolkit 145–154
Developer host only; merge this directory as `toolkit/` (or run in this isolated patch). No personal device touched, no downloads, no secret key, no background custom daemon. Python 3 uses bounded official SDK tools. Commands output JSON. Run `python3 -m unittest discover -s toolkit/tests -v`. Existing SDK testing CLI remains primary for `device selftest`, explicit ADB install/run/instrument/profile and Blood timing.

```sh
python3 toolkit/toolkit.py new-workspace /tmp/demo --package local.example.demo
python3 toolkit/toolkit.py manifest /tmp/demo/app/AndroidManifest.xml
python3 toolkit/toolkit.py merge-check /tmp/demo/app/AndroidManifest.xml
python3 toolkit/toolkit.py gradle-doctor toolkit/gradle-sample
python3 toolkit/toolkit.py --sdk-root /path/to/sdk emulator-doctor
```

The scaffold creates an app and a local Blood logic dependency. It does not replace full SDK adapter wiring; test native project build and workspace dependency linking with the pinned compiler. Static merge-check is deliberately conservative; does not implement manifest placeholders, library overlays, or Android's merger. Gradle sample is unbuilt because no local Gradle/AndroidX environment was verified.

For explicit authorization on a **disposable test device** only:
```sh
# Discover through standard Android SDK ADB using existing SDK command
./blood-android device devices
python3 toolkit/toolkit.py --sdk-root /path/to/sdk crash --serial SERIAL --confirm-device SERIAL --package local.example.demo
python3 toolkit/toolkit.py --sdk-root /path/to/sdk perfetto --serial SERIAL --confirm-device SERIAL --package local.example.demo
python3 toolkit/toolkit.py --sdk-root /path/to/sdk energy --serial SERIAL --confirm-device SERIAL --package local.example.demo
python3 toolkit/toolkit.py --sdk-root /path/to/sdk reload --serial SERIAL --confirm-device SERIAL --package local.example.demo --apk ./app.apk --activity .MainActivity
```

All device operations use exact selected serial and recheck ADB table. No raw logs/traces, no force stop/uninstall/clear, no automated emulator start. Crash/ANR counts are PID-scoped and may miss OS/service-only markers and prior crashes; no raw output retained. Perfetto queries capability only, no traces collected. Energy reports whole-device battery context; not app power consumption. Reload verifies local package+signature then updates and launches; not live code injection or true hot reload.

| Check | Implemented/proof | Remaining |
|---|---|---|
|145|Two-module scaffold generation host fixtures pass|Compile/link on pinned toolchain not checked|
|146|Manifest permission, export and conservative merge-conflict preflight fixtures pass|Actual manifest merger and broad AndroidX overlay compatibility not checked|
|147|Pinned Gradle/AndroidX sample source + discovery pass|No Gradle binary in actual host, assembly and runtime unverified|
|148|Existing machine-readable fixture runner plus added tests (9 pass)|Actual target runner unverified|
|149|Existing authorized instrumentation CLI|No instrumentation APK/UI automation run in cloud|
|150|Bounded emulator acceleration and AVD discovery fixture pass|Actual emulator missing; no boot/orchestration test|
|151|Existing frame/jank parser + Perfetto capability probe fixture|No trace collection or real profiling evidence|
|152|Redacted counts and crash parser fixture pass|No real crash/ANR captured|
|153|Explicit selected-device signed update and launch path|Not hot reload; no real device action run|
|154|Battery context parser fixture pass|No controlled sustained energy benchmark|

Rows 88–100: reuse integrated SDK host verification, no duplicate Android device proof. `diagnostic/ToolingLane.java` reports SKIP on diagnostic phone with distinct host-vs-physical descriptions; integration test can separately present actual evidence for checks it itself runs. No phone hardware claims based on logs.

Actual probes: `toolkit/tests/emulator-doctor.json` tool missing; `toolkit/tests/gradle-doctor.json` sample detected, Gradle missing. Fixture report `toolkit/tests/results.log` 9 tests pass. Prior integrated device toolkit test count 40/40 is separate; do not combine into claim of real Android runtime.
