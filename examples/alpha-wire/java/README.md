# Generic Android platform-service consumer (source-only test)

The Java ExampleActivity is independent of prior sample application. It uses the reusable presence, SAF, key and bounded transport classes bundled alongside ExampleActivity.java in this directory. It is a separate activity/consumer and not a feature of the prior sample application APK.

Use a distinct package/application ID and NativeActivity manifest metadata for the host native library. Requires min API 30, target SDK 35, USE_BIOMETRIC, no broad storage permission. Do not set exported providers or send private credentials. Example source does not share old app signing keys.

## Wire contract
public void request(int op, byte[] payload) enqueues a UTF-8 JSON request with unique caller requestId matching [A-Za-z0-9_-]{1,64}, max 4096 bytes. public byte[] poll() consumes an event or returns null. The generic Blood package supplies typed wrappers, not prior sample application opcodes. SDK sample has no wake JNI symbol, so host must poll pending operations. Response shape, all data fields always present:

    {"requestId":"caller_1","kind":"capabilities|presence|document|crypto|cancel|save|digest|error","status":"ok|cancelled|denied|unavailable|not_authenticated|invalid|error","message":"safe explanation","data":{"displayName":"","mime":"","size":0,"handle":"","canAuthenticate":false,"canPick":true,"canKey":true,"keyRoundtrip":false,"sha256":"","byteCount":0}}

- 1 probe {requestId}: reports API capability declarations, not physical provider/crypto health.
- 2 authenticate {requestId}: prompts OS device credential/strong biometric. Success starts a nonrenewing short session. Failed/canceled presence is not_authenticated; the platform adapter intentionally doesn't reveal detailed biometric error reasons.
- 3 pickOpen {requestId,mime}: user chooses one document in Android system picker. On success returns provider display name/mime and random process-local opaque handle. Handle holds a scoped content URI permission only inside Java, not a raw URI, filesystem path or durable token. Size initially unknown (0). Only current authenticated selection remains valid.
- 4 keyRoundtrip {requestId}: authenticator-bound, non-exportable AndroidKeyStore AES-256-GCM dummy round-trip; only boolean success is returned, never key/plaintext/ciphertext. Actual Keystore on-device test required.
- 5 cancel {requestId,targetRequestId}: matching active request only; fences stale Activity results, signals provider and attempts stream close, returns canceled status. Completed external writes cannot be undone.
- 6 pickSaveDemo {requestId}: opens user-selected destination; writes only encrypted synthetic demo bytes (not a backup; ciphertext is bound to this device key). Reports number of bytes written to provider; does not claim cloud upload completion.
- 7 readDigest {requestId,handle}: computes SHA-256 and count for current selected document using max 8 MiB bounded cancellable read, returns digest/byte count, no raw bytes. This is a local demo, don't log names or digests or forward them outside app without user authorization. Selection handle cleared with session/background lock.

The sample's Android provider operations require real device verification, including denied/canceled pick, oversized provider data, stale result, lock/rotation/restart, provider faults, encrypted write and close, and no plaintext persistent output. Calls are asynchronous and only one request is active; never assume success until matching requestId result. On ordinary Activity background or device lock, it cancels pending work and invalidates selected handles. If a provider stalls after cancellation, that worker may remain blocked but no result is published to a subsequent request. No actual device or account tested, no cloud API integration, no Play Store or stable SDK claims.

The generic components were authored using standard Android API contracts; no Rune source copied. Public distribution/license selection and upstream package review remain future work requiring project-owner approval. SDK consumer host integration should choose a project license explicitly.

Standalone compile uses ExampleActivity plus the eight bundled reusable helper Java files. DeviceKey and NativeStore are Vault-specific and intentionally not in the SDK sample.
