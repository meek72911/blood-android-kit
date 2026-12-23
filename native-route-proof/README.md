# Row 96 isolated real JNI roundtrip (partial NativeActivity scope)

This proof is derived from the existing diagnostic native source. It does not change the current diagnostic or use user files, biometrics, camera, network, cloud accounts, or external processes.

- Blood exports JNI NativeRouteCheck.nativeStart and nativePoll.
- Java calls JNI from the main thread, one operation at a time. Scoped JNI C adapter binds the supplied real IntegratedActivity only for that native call and clears the thread-local receiver before returning. No global Activity JNI reference.
- Blood invokes typed android.core.lifecycle, android.media.device.capabilities, android.data.capabilities; blood_bridge_request JNI calls the actual inherited Java request(int,byte[]), which routes to CoreServices/MediaDeviceService/DataServices using the real host.
- Java schedules bounded polling (25 ms intervals, 3.5s/lane) on its main looper. Each native poll uses actual host poll() queue then validates expected request ID, kind and status with real Blood decoders. A three-lane success yields mask 7, not fixture mask 31. Any timeout, stale/malformed result, or lane failure stops immediately.
- Original synthetic nativeSelfTest retained and independently callable.

## Integration (optional)
Use java/NativeRouteCheck.java in the Java diagnostic; link its own ARM64 libsdkdiagnostic.so replacing the old fixture-only lib only when a new separately authorized build is being prepared. Ensure library is loaded by existing diagnostic. Construct new NativeRouteCheck(activity).run((mask,state,detail)->...) only when the Activity is resumed/focused and the diagnostic owns the mailbox, with no other queued or pending operations. Do not simultaneously run another Java poll loop. Do not advance the rest of test suite until callback. If failed or interrupted, reset/relaunch host before running a second suite (may have late responses).
The host is currently an ordinary Activity, not a full NativeActivity. Even if mask 7 passes on physical Android, row 96 full NativeActivity lifecycle remains SKIP/partial. Build and ABI proof are not Android runtime evidence. No physical Android device/emulator available here.

Source differs from prior native proof only in bridge C/Blood package, app Blood package and Java helper. Compiler/NDK pinned Blood 0.0.19 and r27c via original narrow LLVM intrinsic temporary repair. See route-check.log, route-build.log, route-elf.log, java-check.log after validation.
