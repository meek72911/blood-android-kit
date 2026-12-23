# Optional fixed-endpoint GET

API 30–35. Include `src/BoundedHttps.java` and android.permission.INTERNET only
when chosen. Disable cleartext in the host. No requests on construction, retries,
telemetry or registration. Instantiate once from a developer-reviewed constant,
never a user-provided URI or intent. For example, using a reserved test hostname:

    BoundedHttps status = new BoundedHttps("https://status.example.test/v1/state", 4096, 3000);

Call `status.get()` on a worker after host consent. The constructor fixes the one
permitted destination. Absolute HTTPS URLs with a lowercase ASCII DNS hostname,
default port and plain absolute path only. No query, fragment, port, user info,
dot segments or escaping. Limits are 1–1048576 response bytes and 50–30000 ms
total caller budget. Invalid policy raises IllegalArgumentException. IO failures,
status other than 200, redirects, content coding, busy workers and size violations
fail closed with IOException. Treat bytes as untrusted. Validate before use.
Callers can interrupt their waiting thread. The response is discarded on timeout.
DNS, TLS and transport cleanup can outlive cancellation. Two workers and two
queue positions are shared across clients. Never infer server-side cancellation.

Uses [platform HTTPS](https://developer.android.com/reference/javax/net/ssl/HttpsURLConnection)
and default hostname validation. The host must preserve platform trust, hostname
verification, DNS, URL handling, proxy and authentication defaults. A process-wide
cookie handler blocks requests. Use only public, anonymous resources. Do not
configure a global authenticator, private client certificate, custom trust manager
or shared credentials. There is no token API. The service and intermediaries can
observe connection metadata, including the source IP. No caching requested.
Disable this module entirely for offline builds. Pinning is absent. Document
endpoint ownership and assess [rotation and backup pins](https://developer.android.com/privacy-and-security/security-ssl)
per service. Independent service authentication remains the host's responsibility.

From the SDK root run

    ANDROID_JAR="$ANDROID_SDK_ROOT/platforms/android-35/android.jar" ./shield/network/test/run.sh

The 23 JVM checks use only an in-memory transport. API compilation is separate.
Five additional Linux tests use two ephemeral loopback HTTPS servers, temporary
certificates, and an isolated JVM trust store. The transport fixture connects only
to 127.0.0.1. It checks a valid chain, untrusted CA, wrong hostname, redirect and
oversized response. Production code retains normal trust settings. Android traffic,
DNS behavior, endpoint rotation and platform trust still require device tests.
