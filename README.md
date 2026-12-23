# Blood Android Kit

[Blood Shield · optional security module](shield/README.md) · [Test coverage and limitations](shield/TESTING.md)

**Experimental Android SDK and developer CLI for the Blood programming language.**

Alpha 0.3.1 · Android ARM64 · Linux x86-64 build host

Build and test native Blood components for Android while using documented Android platform services for permissions, storage, media, authentication and networking. This is an independent community project, not an official Anomaly or Android SDK release.

> **Alpha:** API contracts may change. This kit is for development and synthetic testing, not production-sensitive applications. It does not provide a complete Android framework, secure vault, stable package registry or phone-based IDE.

## What it includes

| Layer | Included |
|---|---|
| Developer CLI | Blood-native dispatcher, Python process driver, project scaffold, cross-compilation, APK packaging/signing/verification |
| Core | Typed lifecycle, permissions, OS presence authentication, synthetic Keystore test, scoped documents and bounded streams |
| Media | Capability queries, selected media, metadata and thumbnails, system-camera preview, synthetic codec/audio/device tests |
| Data | App-private preferences/SQLite, bounded HTTPS GET/cache, text share and local notifications |
| Native UI | Separate Blood UI/NativeActivity template and explicit Android host sample |
| Testing | Host/VM checks, SDK compile/D8 gates, opt-in ADB metrics, diagnostic source, independent synthetic consumer and release validation |

Optional modules are not all wired into the default host. The default Hello scaffold proves JNI linkage and the build chain, not a full app. Read [feature coverage](docs/FEATURE-MATRIX.md) and [API integration](docs/API-GUIDE.md) before choosing modules.

## Quick start

Install trusted, pinned prerequisites: Blood **v0.0.19 (#5e13f0cd)** with matching std-store, JDK 17/21, Python 3, Android platform 35, build-tools 35.0.0 and NDK r27c. See [Getting started](docs/GETTING-STARTED.md) for exact environment setup and source bootstrap.

From the repository root, after setup:

```sh
export BLOOD_CC="$PWD/toolchain/cc-intrinsic-repair.py"
./toolchain/bootstrap.sh
./blood-android doctor
./blood-android check-host
./blood-android check-blood
./blood-android check-android
./blood-android new ./hello --package local.example.bloodtest
./blood-android build ./hello
./blood-android package ./hello
```

The result is an aligned **unsigned APK**. See the [signing and test workflow](docs/TESTING.md) to sign with an explicitly selected private test key, verify the artifact and test on a disposable device. No command automatically installs on a phone.

## Architecture

```text
Blood application / typed API modules
    │ request(op, UTF-8 JSON) / poll() on foreground UI thread
    ▼
android.bridge — bounded C/JNI transport
    ▼
Explicit Android Activity host
    ├── core: scoped storage and presence
    ├── media: Android media and device service calls
    └── data: storage, network and notifications
```

App policy owns consent, permission decisions, timeouts, lifecycle, persistence and error handling. A bridge return of true means dispatch, not completion. Poll and validate the matching typed result. No custom background daemon or external AI service is required.

## Verification

The fixed 160-check matrix records separate host, compile, artifact and device evidence. Its current combined development summary is **64 passed (60 device, 4 host), 0 failed, 86 skipped or partial, 10 not implemented**. This is not 64 physical-device passes, not production certification and not a unified 0.3.1 device rerun. A subsequent synthetic muted-audio retest succeeded; arbitrary user-selected audio remains partial.

The build chain and native ARM64 ELF/APK alignment have been verified. Java adapters compile against SDK35 and native/VM protocol probes have evidence. Independent synthetic consumer has its own proof. Full OEM/API coverage, NativeActivity lifecycle, TalkBack, general IME composition, provider/network edge cases, alternative rendering and app performance require implementation or further testing.

## Repository map

- `bridge/`, `core/`, `media/`, `data/`, `host/`: reusable platform modules and host.
- `toolchain/`, `testing/`, `verify/`: build CLI and scoped verification.
- `diagnostic/`, `native-route-proof/`, `ui-acceptance/`: diagnostic and experimental proof sources, not production apps.
- `data-extended/`, `media-scoped-experimental/`: optional alpha modules, not enabled by default.
- `release-acceptance/`, `toolkit-acceptance/`, `core-acceptance/`: developer test and release tooling.
- `docs/`: [setup](docs/GETTING-STARTED.md), [typed API](docs/API-GUIDE.md), [testing and upgrades](docs/TESTING.md), [feature coverage](docs/FEATURE-MATRIX.md), [160 acceptance checks](docs/MASTER-160.txt), [benchmarks](docs/BENCHMARKS.md), [compatibility](docs/COMPATIBILITY.md) and [attribution](docs/NOTICES.md).

## Security boundaries

Use synthetic files and explicit, user-initiated Android actions. Generic preferences, SQLite and cache are unencrypted. The Keystore demo uses synthetic bytes; it is not a production authenticated record store. Never log selected documents, credentials, media bytes or account details. Never bypass Android permissions, install untrusted artifacts or share signing keys. Network operations require explicit app policy and scoped permissions; no insecure TLS overrides.

## Licensing

This project is released under the [MIT License](LICENSE). Reused upstream Blood code retains its original MIT copyright and license notices; see [Notices](docs/NOTICES.md).
