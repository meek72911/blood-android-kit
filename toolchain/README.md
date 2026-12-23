# blood-android toolchain alpha

Native command dispatcher in Blood; Python 3 platform driver handles Android build subprocesses and APK metadata. Small shell launcher locates the driver; Android Java fixture only proves JNI entry and UI shell, not a user-facing app. This is a cloud/desktop developer tool, not an Android IDE or phone compiler.

## Supported host
Linux x86_64. Pin Blood v0.0.19 compiler 5e13f0cd (official archive with matching std-store), NDK r27c (27.2.12479018), Android platform 35, build-tools 35.0.0, JDK 17 or 21. Python3 and standard Linux utilities. Set `BLOOD` to the official binary, `BLOOD_CC` to a compatible host Clang 16+ for bootstrapping, `ANDROID_NDK_HOME`, `ANDROID_HOME`; optional `BUILD_TOOLS_DIR`. No daemon, no automatic downloads. Toolchain paths not bundled; reuse known trusted installations. On the pinned release, this CLI uses an isolated temporary-IR fix for a missing LLVM funnel-shift declaration. Export `BLOOD_CC="$PWD/cc-intrinsic-repair.py"` before bootstrap; it delegates to NDK clang.

```sh
export BLOOD_CC="$PWD/cc-intrinsic-repair.py"
./bootstrap.sh
./blood-android doctor
./blood-android new /tmp/blood-hello --package local.blood.hello
./blood-android build /tmp/blood-hello
./blood-android package /tmp/blood-hello
# explicit new, private debug key; never overwrites existing keys
./blood-android sign /tmp/blood-hello --mode debug --keystore /tmp/blood-sdk-debug.p12
./blood-android verify /tmp/blood-hello/out/app.apk
```

For a subsequent build/sign, reuse an existing explicitly chosen keystore with `--mode release --keystore PATH --alias ALIAS --pass-file PRIVATE_PATH`. Mode describes the reuse policy, not release readiness; it does not create production signing keys. Keep key/password outside the project and never publish them. The default debug alias is sdkdebug; generated password file next to key uses owner-only permissions. Verify before sharing any artifact. Existing output APKs may be refreshed explicitly by build/package/sign, but existing projects and signing keys are not overwritten. `install` and `run` return a clear message: use the separately reviewed device-testing scripts with explicit serial and approval.

Use --package with a unique lower-case three-component application ID; scaffold updates manifest, Java bridge, JNI export and Blood declarations consistently. A project has a Blood package and `android-build.json` specifying entry symbol, library basename, minApi=30, and an AndroidManifest.xml targeting SDK35. Optional `platform/*.java` and `res/` are built using JDK and aapt2, d8. Blood performs native cross-compilation. A configuration can name an entry such as `family_vault.main`; dependencies and C host are provided by the project. Build only trusted projects, since native code and compiler configuration execute on the host. `BLOOD_ANDROID_INTRINSIC_REPAIR=1` is an opt-in isolated generated-LLVM-declaration workaround for Blood 0.0.19 complex UI compile; compiler itself unchanged. No socket permission bypass.

`verify` checks signed APK with apksigner, package/SDK via aapt2, ZIP integrity, native arm64 ELF 64-bit and LOAD segment alignment >=16KiB, native APK entry alignment 16KiB. It saves (and refreshes) adjacent <APK stem>.manifest.json; reserve that filename for the verifier. An APK verified here is not device-runtime tested; reproducibility of signed bits is not asserted.
