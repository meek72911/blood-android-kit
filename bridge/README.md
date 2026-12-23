# android.bridge — Blood Android SDK alpha
Typed Blood transport package for Android NativeActivity apps, using a bounded C/JNI bridge and a main-thread Java platform adapter.

## API
- android.bridge.send(op,payload) / send_json<T>: dispatch a bounded UTF-8 request to the adapter's main-thread handler.
- receive_result(mut output) returns Idle, Data(n), Unavailable or TooLarge; the consumer owns the buffer (at least MAX_EVENT=512 KiB).
- android.bridge.mobile typed SDK example protocol: request IDs, capability probe, user presence, explicit document picker, synthetic auth-bound key roundtrip, cancel, synthetic user-approved save, bounded selected-file digest. The independent Java ExampleActivity implements this contract; the prior sample application has its own document-specific schema and must not mix opcodes.
- mobile.decode(payload,expected_id) rejects wrong IDs/unknown statuses. Only an opaque selected file handle and safe display metadata (or digest of explicitly-selected file) are returned. No filesystem paths or raw document/key bytes.
- Keep one outstanding request or maintain a request ID registry. Never authorize operations merely because the UI is unlocked; adapter must fence async callbacks, verify platform auth and enforce Keystore policy.

## Host contract
Java public void request(int op, byte[] payload) must post to main Handler; public byte[] poll() transfers one event or returns null. Native bind/unbind occur in Activity create/destroy. The Java adapter should bound/clear queue, emit lock or error explicitly, and wake native frame through the documented Activity method. The generic transport checks JNI exceptions, maximum sizes, thread attachment and wipes response byte arrays. Application-specific Android permission and URI ownership rules remain the adapter's responsibility.

## Portability
Only Android ARM64 NativeActivity host tested at link level. Android callback runtime and physical user flows remain unverified. Host pure typed decoder tests use synthetic fixtures. Use OS AndroidKeyStore authenticated encryption, never unaudited Blood crypto for sensitive documents. No broad storage permissions or raw JNI pointers exposed to the Blood consumer. This package is experimental alpha. Existing Java reusable Presence, AuthenticatedKey, SafDocuments, ResultMailbox classes and independent ExampleActivity are platform-side reusable pieces, not Blood-only OS services. App UI remains Blood.

## Attribution
Official Anomaly Blood v0.0.19 NativeActivity/Vulkan C23 host is MIT; exact package lock and LICENSE-BLOOD.txt included with app. Patterns informed by documented Anomaly Rune Android SAF and presence callbacks, not a bundled Rune app. See the example's attribution/source notices. No claim of upstream fixes or contribution approval.
