# Blood Shield

Optional source module for Blood Android Kit. The kit routes the shield command to a local policy and build tool. Existing apps keep their current files, permissions, manifests, network behavior and keys. Nothing is injected into consumer projects. The examples are experimental. Use synthetic data in a disposable test environment.

## Try a policy

From the repository root with Python 3.11+ and a new output path, run

```sh
./blood-android shield --help
./blood-android shield init demo-policy.json
./blood-android shield configure demo-policy.json --profile advanced
./blood-android shield modules demo-policy.json
./blood-android shield check demo-policy.json
./blood-android shield report demo-policy.json --markdown
```

A policy contains version 1, a profile and a modules array. Only custom accepts explicit modules. See [examples](profiles/). The graph reports requested dependencies and permissions. Check accepts only implemented reference combinations. A passing check means the plan matches an example. It does not inspect an installed app or prove runtime enforcement.

| Profile | Reference | Scope |
|---|---|---|
| essential | calculator | Blood policy and calculator |
| standard | files | System picker and scoped read-only fixture sharing |
| advanced | vault | Android Keystore, authentication and synthetic recovery |
| custom | finance | Local approval of a fictional action |
| custom | dashboard | Four example screens in one sandbox |
| custom | autotest4 | Dashboard with offline diagnostics including encrypted SQLite rows |
| high-assurance | planning only | Requires an owned service. Check and build reject this plan |

## Build a local test app

Follow [kit setup](../docs/GETTING-STARTED.md) for pinned Blood 0.0.19 and its store, Linux x86-64, NDK r27c, Android platform 35 and build tools 35.0.0. Use JDK 21 on PATH, GCC, Python 3.11+ with cryptography and local loopback for the tests. Reference apps target API 35, minimum 30, arm64-v8a only. Set the kit environment variables before running these commands.

```sh
export ANDROID_JAR="$ANDROID_HOME/platforms/android-35/android.jar"
export BLOOD_CC="$PWD/toolchain/cc-intrinsic-repair.py"
./toolchain/bootstrap.sh
./blood-android build shield/native
sh shield/native/publish.sh android
mkdir -p shield/out
./blood-android shield build vault shield/out --policy demo-policy.json > shield/out/vault.json
```

Each build creates a fresh disposable signer and refuses to overwrite an APK. Use a clean output directory. A new signer cannot update a previous installation. Keep existing installations intact. Preserve the receipt independently and replace the two placeholders with its trusted signer and sha256 values.

```sh
./blood-android shield verify vault shield/out/vault.apk SIGNER_SHA256 APK_SHA256
```

Verification requires the same native outputs and build tools. It checks the exact digest, signature, archive layout, manifest, resources, native code and basic DEX structure. An untrusted receipt cannot authenticate a download. All six example apps omit Internet permission. The four with authentication request USE_BIOMETRIC. No command installs an app.

## Integrate selected sources

* Use [the Blood policy](native/main.blood) with [Policy.java](native/Policy.java) for the fixed version, module IDs and input bounds. An accepted ID conveys no authority. Keep the JNI names in [rules.pro](rules.pro).
* For private records, include [Vault.java](vault/src/Vault.java) and the ARM64 libshield_publish.so built above. Follow [the full contract](vault/README.md) and the [Android host](android/vault/). Bind a fresh Keystore cipher to the system prompt for each operation. On success call Vault.seal with the approved encryptor, metadata and payload, then Vault.publish with a new app-private slot and ciphertext. On read use Vault.read and Vault.decrypt to prepare the decryptor, authorize that cipher, then close the Vault.Document returned by Vault.open after use. Run storage work off the UI thread.
* Publication uses a verified same-directory temporary file and the public NDK renameat2 operation with RENAME_NOREPLACE. Unsupported filesystems fail closed. Keep the old slot and key until recovery is verified. There is no automatic migration, secure-erasure guarantee or malicious rollback defense. The basic format caps data at 8 MiB and metadata at 4 KiB. Streaming with Tink is optional and separate.
* [Encrypted rows](vault/database/EncryptedRows.java) protect selected payloads. SQLite schema, access patterns and unencrypted fields remain visible. [HTTPS](network/README.md) is a separate adapter. [The service model](service/README.md) uses synthetic trust decisions only. Hosts own account recovery, endpoint trust, recipient selection and authorization.

Read [tests, timing and open controls](TESTING.md) before integration. A compromised host can read authorized plaintext. Secure window flags cannot control all keyboards, external providers, accessibility services or recipients.

## License and dependencies

Original Shield source and synthetic tests use the kit [MIT license](../LICENSE). External tools and libraries retain their licenses. No dependency binaries or signing keys are bundled.

* [Google Tink Android](https://github.com/tink-crypto/tink-java) 1.24.0, Apache-2.0, optional streaming. See [artifact and digest](vault/README.md).
* [PyCA cryptography](https://cryptography.io/en/latest/faq/) under Apache-2.0 or BSD-3-Clause for host checks and service examples.
* [Android SDK and NDK](https://developer.android.com/studio/terms) under their applicable terms, including R8 and D8 from the Android build tools. Supply the JDK and Blood toolchain separately.
* Control identifiers refer to [OWASP MASVS](https://mas.owasp.org/MASVS/) by the OWASP Foundation and contributors, CC BY-SA 4.0. The assessment summaries are project observations.
