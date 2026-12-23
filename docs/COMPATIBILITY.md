# Compatibility and release limits

This is an independent experimental Android developer kit built around Blood, a pre-alpha language. The Android SDK adapters are Java and the JNI transport/native host use C; Blood owns typed request/results and app code. The native UI path and optional media/data extensions are separate experimental components. This is not an all-Blood reimplementation of the Android platform, nor a promise of full API parity.

| Area | Evidence / limit |
|---|---|
| Host | Linux x86-64; desktop/cloud developer workflow. Windows and macOS host builds unverified. |
| Compiler | Blood v0.0.19, compiler revision 5e13f0cd, matching standard store. Newer Blood compatibility unverified. |
| Android tools | SDK platform 35, Android build-tools 35.0.0, NDK r27c (27.2.12479018), JDK 17 or 21, Python 3. JDK compatibility beyond pinned checks is not asserted; full two-JDK CI matrix unrun. |
| Android build policy | ARM64 (arm64-v8a) only; min API30 / target API35. Build policy is not proof every Android 11–37 release and OEM works. |
| Physical phone report | Historical diagnostic 0.3.0 full run, ARM64 API37, 4096-byte pages; 0.3.1 targeted audio retest only. Not full API37 acceptance. Other candidate additions not physically validated. |
| Other CPU ABIs | x86_64, armeabi-v7a and other ABIs not verified/supported by current native packaging policy. |
| 16 KiB page sizes | Signed ARM64 diagnostic archives passed 16 KiB native ELF LOAD and APK ZIP alignment checks. Actual boot/install/launch/functional test on 16 KiB Android remains unverified. |
| ADB / emulator | Fixture tooling exists; actual emulator/KVM/ADB target unavailable on measured cloud host; no full device matrix. |
| UI / GPU | Blood-native NativeActivity and Vulkan reference paths compile/link; real rendering, text input, gestures, rotation, accessibility, fallback and frame pacing remain device acceptance work. Later UI-host candidate code is experimental. |
| Authentication/storage | Android platform Keystore and presence APIs with dummy tests. Scoped file selection/opaque handles. No universal security certification, no broad base storage permission. Generic preference/SQLite/download cache is not encrypted. |
| Media / device services | Historical synthetic decode/camera result and scoped runtime checks, subject to explicit permissions/provider and OEM behavior. Full-resolution camera, continuous preview, playback controls, audio capture, BLE/NFC accessory, background/lifecycle and export acceptance are incomplete or unverified. |
| Gradle / AndroidX | Sample/discovery tooling does not prove full plugin/dependency integration. |
| Cloud | No automatic cloud backup/sync or unrestricted provider/storage access. Actual cloud account and provider operations require explicit selection and opt-in. |
| Release/update | Offline signatures and static package/SDK/ABI/alignment verification performed for historical diagnostic; no production signing or verified safe migration/rollback of real user data. |

Android API level and target SDK differ: targeting 35 does not mean a test on an API37 phone verifies every API37 behavior. 16 KiB file alignment likewise does not establish runtime compatibility. See Android's [page-sized binary requirements](https://developer.android.com/guide/practices/page-sizes).

Do not disable Android safety controls, request broad privileges, or substitute raw filesystem paths for scoped URI grants to work around a blocked feature. This kit is for controlled development and small tested components. Real app deployment requires threat modeling, dependency review, independent review of platform permissions/storage/auth, actual hardware acceptance and safe update/data recovery.

## Attribution

This project is independent, not affiliated with or endorsed by Anomaly. Blood upstream is MIT; original upstream C23/Vulkan host materials retain their MIT license in the accompanying source tree. Rune Android documentation was consulted as a reference; no Rune source is claimed as this kit's own implementation. Android SDK/NDK, system images, JDK and compiler installation are separately sourced prerequisites, not redistributable binaries supplied by this repository. See [NOTICES.md](NOTICES.md) and the repository license for exact distribution terms; upstream MIT does not by itself license original integration code.
