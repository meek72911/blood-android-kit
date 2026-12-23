# Gradle/AndroidX integration sample (unbuilt)
This demonstrates packaging the pinned Blood fixture and an AndroidX Activity; not a complete Gradle plugin or verified compatibility.
1. Using the SDK pinned toolchain, run `blood-android new /tmp/blood-gradle --package local.blood.gradlesample`, then `blood-android build /tmp/blood-gradle`.
2. Copy its `out/libbloodapp.so` into `app/src/main/jniLibs/arm64-v8a/`.
3. Use a trusted Gradle 8.9 installation and JDK17 with SDK35: `gradle --offline :app:assembleDebug`. If dependencies are missing, resolve exact pinned dependencies yourself through approved sources. No wrapper or signing secrets are shipped.
4. Verify APK and sign/test on a disposable device per SDK documentation. Do not claim AndroidX build/runtime compatibility before executing these steps.
