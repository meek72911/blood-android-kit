# Getting started

This guide targets Linux x86-64 desktop/cloud development, not a phone compiler. App ABI is arm64-v8a, min API 30 (Android 11), target/compile SDK35. Other hosts and Android ABIs are not established by this release.

## 1. Install trusted toolchains

| Requirement | Pinned version |
|---|---|
| Blood | v0.0.19, compiler commit 5e13f0cd, matching std-store |
| Android NDK | r27c / 27.2.12479018 |
| Android SDK | platform 35, build-tools 35.0.0 |
| JDK | 17 or 21 |
| Python | 3 |
| Optional device tools | Official platform-tools (adb); emulator/system image separately |

Obtain Blood from [official releases](https://github.com/anomalyco/blood/releases) and Android toolchains through [official Android SDK tools](https://developer.android.com/tools) and [NDK downloads](https://developer.android.com/ndk/downloads). Verify vendor checksums where published; keep compiler and std-store together. This repository does not download or bundle those toolchains or Google emulator images.

For a correctly installed command-line SDK manager, install pinned Android components explicitly:

```sh
sdkmanager "platforms;android-35" "build-tools;35.0.0" "ndk;27.2.12479018" "platform-tools"
```

Use a writable dedicated development folder and temporary directory. Build only trusted sources; native compilation executes local tools and source-defined configuration.

## 2. Configure the environment

Replace placeholders with actual installed paths:

```sh
export BLOOD=/path/to/blood-0.0.19/blood
export ANDROID_HOME=/path/to/android-sdk
export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/27.2.12479018"
export BUILD_TOOLS_DIR="$ANDROID_HOME/build-tools/35.0.0"
export JAVA_HOME=/path/to/jdk-21
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$(dirname "$BLOOD"):$PATH"
"$BLOOD" --version
java -version
```

From repository root, compile the host CLI from source:

```sh
export BLOOD_CC="$PWD/toolchain/cc-intrinsic-repair.py"
./toolchain/bootstrap.sh
./blood-android help
./blood-android doctor
./blood-android modules
```

The compiler wrapper delegates to pinned NDK Clang and only repairs missing funnel-shift intrinsic declarations in temporary generated LLVM IR. The compiler itself is unchanged. This is a specific workaround for the pinned pre-alpha release, not a general compiler patch. CLI is a Linux executable, not an Android APK.

## 3. Run the checks

```sh
./blood-android check-host
./blood-android check-blood
./blood-android check-android
./blood-android device doctor
./blood-android device selftest
```

Host tests cover JVM/Python bounds, lifecycle and fixture guards. Blood uses VM typed contract tests. Android checks compile combined Java and D8; no APK is installed. Device doctor only reports tooling availability; selftest is synthetic.

Independent source consumer:

```sh
bash release-acceptance/consumer/run.sh "$PWD" ./out/consumer-proof
```

This creates an isolated workspace, copies reusable packages and runs the synthetic catalog model's Blood check, VM tests and lint. It does not launch Android.

## 4. Build a first app

```sh
./blood-android new ./hello --package local.example.bloodtest
./blood-android build ./hello
./blood-android package ./hello
```

Use a unique, lowercase dotted application ID. The scaffold refuses to overwrite an existing project. It creates a small Blood package with a JNI native answer, package lock, Android manifest, Java Activity and android-build.json:

```json
{"entry":"hello_android","library":"bloodapp","minApi":30}
```

The packager compiles flat platform/*.java files, D8 and optional resources, then puts the ARM64 library uncompressed into a 16 KiB-aligned unsigned APK. It does not automatically include all modules or a complete UI host. Follow [API-GUIDE.md](API-GUIDE.md) for SDK consumption, then [TESTING.md](TESTING.md) to sign and verify.

## Troubleshooting

- Wrong Blood compiler / missing std-store: install the pinned distribution as a unit, set BLOOD to that binary and check its version.
- Host CLI missing: run bootstrap from the repo root. Restore executable bits for repository scripts in your own checkout if needed.
- Missing SDK/build-tools: point ANDROID_HOME to SDK root and BUILD_TOOLS_DIR to the 35.0.0 revision containing aapt2, d8, apksigner and zipalign; doctor verifies source properties.
- Wrong NDK: ANDROID_NDK_HOME must point to r27c. Build host is pinned Linux x86-64.
- Missing LLVM funnel-shift declarations: use the narrow documented bootstrap wrapper; complex Android projects may explicitly opt in with `BLOOD_ANDROID_INTRINSIC_REPAIR=1 ./blood-android build ./hello`. Do not patch compiler security checks.
- UI dependency provenance: use the pinned compiler and run `blood pkg fetch` in the UI sample workspace to validate lock receipts. Do not forge receipts.
- Device tools absent: install official platform-tools on a suitable host; no hidden phone/GPU access assumed. Never bypass Android authorization or sandbox restrictions.
- Provider/auth failure: unavailable, denied or cancelled is a real result, not permission to suppress OS protections.
