# Building, signing and testing safely

Use a dedicated disposable emulator or test device, synthetic records and explicit user permission. Separate a host compile, verified APK, actual launch, user-observed feature and performance measurement. None substitutes for another.

## Sign a new test application

After the Hello build/package in [Getting started](GETTING-STARTED.md), create a new private key outside the repo. This key signs only your test application. The CLI refuses to overwrite an existing keystore.

```sh
mkdir -p "$HOME/.local/share/blood-android-test"
./blood-android sign ./hello --mode debug --keystore "$HOME/.local/share/blood-android-test/hello.p12"
./blood-android verify ./hello/out/app.apk
```

The debug operation creates a distinct key and private password file alongside it. Default test alias: sdkdebug. Keep key/password private and backed up securely if you intend to update this app; never place in a repository, release archive or issue. Verification checks real APK signature, package/SDK levels, ARM64 ELF and 16 KiB native and ZIP alignment, APK integrity and SHA-256; adjacent app.manifest.json is generated. Verification is not an installed-device test.

For future updates, retain the exact original signing identity, application ID and ABI/min API. Increment versionCode in your manifest, perform a fresh build/package and explicitly reuse the original key:

```sh
./blood-android sign ./hello --mode release --keystore /private/path/to/test.p12 --alias sdkdebug --pass-file /private/path/to/password-file
./blood-android verify ./hello/out/app.apk
```

Mode release is the explicit existing-key reuse policy, not a guarantee of production readiness. Verify the new APK against the previous one before installing. Do not use another person's diagnostic signer, publicly shared password or debug fixture key for a real product.

## Dedicated device workflow

```sh
./blood-android device doctor
./blood-android device selftest
./blood-android device devices
```

Select the exact authorized serial shown by official ADB. These commands require device serial and matching confirmation; use your own test package, not a personal app. Example with a disposable emulator:

```sh
SERIAL=emulator-5554
./blood-android device install --serial "$SERIAL" --confirm-device "$SERIAL" --apk ./hello/out/app.apk
./blood-android device run --serial "$SERIAL" --confirm-device "$SERIAL" --package local.example.bloodtest --activity .MainActivity
./blood-android device profile --serial "$SERIAL" --confirm-device "$SERIAL" --package local.example.bloodtest --apk ./hello/out/app.apk
./blood-android device logcat --serial "$SERIAL" --confirm-device "$SERIAL" --package local.example.bloodtest --lines 500
```

Check your actual entry Activity in the app manifest before invoking run. Launch success does not prove visual output or UI behavior. Profile reports measurements only when available: startup timings, frame stats, memory, CPU and supplied APK size. No assumption of true achieved display FPS. A crash-marker count is not a full log audit. See [testing CLI](../testing/README.md) for instrumentation and limits. No automated reset, uninstall, forced stop, downgrade, root or unauthorized device action.

## Upgrade safety and rollback

Run the release gate with your explicit, trusted source archive and previous/candidate APKs after the candidate is built:

```sh
python3 release-acceptance/release_checks.py --root "$PWD" --archive /path/to/source.zip --baseline-apk /path/to/approved-old.apk --candidate-apk /path/to/new.apk --evidence-dir ./out/release-proof
```

The source archive uses a SHA256SUMS manifest from the kit packaging workflow; a generic GitHub source ZIP without that manifest will not satisfy archive verification. The release gate validates actual artifact compatibility and metadata, not schema migrations. It does not require the private signing key, does not sign or install, and does not prove data recovery.

Before any non-destructive update, verify same package and signer, strictly higher versionCode and compatible ABI/API. Test actual schema/data migration and backup/restore using only dummy records on a disposable installation. For rollback, build a **newer** compatible APK using the same signer and a safely reversible app-data version, after testing. Never force an Android downgrade or clear/overwrite actual user data to hide a regression.

## Diagnostic evidence

Diagnostic and native UI source are development fixtures, not installable binaries bundled in this repo. The diagnostic APK build workflow requires independently compiled native libraries to exercise native probes; without them it may report unavailable/skipped. Its historical debug signer is not a release key. Never publish a diagnostic rebuilt with a new signer as an in-place compatible upgrade. Use the source-only CLI workflow above with your own keys for new apps.

The 160 fixed-check matrix distinguishes PASS, FAIL, SKIP/partial and NOT_IMPLEMENTED. Combined development evidence 64 passed (60 device + 4 host), 0 failed, 86 skipped or partial, 10 not implemented is not a complete 0.3.1 physical rerun. Muted audio fixture completion does not prove arbitrary audio-file playback. Native contract masks and native-route decoding are narrower than actual rendering, IME, TalkBack or full activity lifecycle.

Keep raw personal logs, file names, tokens, signing material, device serials and private data out of public reports. Share a minimal redacted reproducible case, status counts, build identifiers and actual scope, not unsupported performance or security claims.
