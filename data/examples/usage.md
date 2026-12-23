# Generic SDK caller example

Read README for host binding. The following Blood actions require android.bridge.Platform and unique request IDs; perform based on explicit user action:

    android.data.pref_put("d1", "theme", "cream")
    android.data.pref_get("d2", "theme")
    android.data.db_put("d3", "example", "synthetic text")
    android.data.db_keys("d4", "", 20)

Poll the existing Android bridge; decode only expected ID and kind, e.g. android.data.decode(payload,"d2",.PrefGet). Read status and typed fields. For GET or download-read decode returned body through android.data.body_bytes(body_base64,byte_count). Use unique cancellation IDs. Network/notifications are opt-in; never store or log secrets, user data or private filenames. This is an API usage example, not a separately executed APK.
