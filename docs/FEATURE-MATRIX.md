# Scope and acceptance matrix — 0.3.1-alpha

The fixed 160-check development matrix is in [MASTER-160.txt](MASTER-160.txt). Its current combined evidence summary is 64 PASS (60 device + 4 host), 0 FAIL, 86 SKIP/partial and 10 NOT_IMPLEMENTED. This is not a physical 0.3.1 full rerun or a production readiness rating. Host checks, native linkage, selected device operations and full feature acceptance are different kinds of evidence. A synthetic muted-audio fixture retest succeeded; user-selected audio playback remains partial.

| Area | Included | Boundary |
|---|---|---|
| Toolchain | Native Blood CLI + Python build driver; official compiler/NDK/aapt2/D8/zipalign/apksigner | Linux x86-64 pinned host; ARM64; no Android compiler/IDE or Gradle/AAB integration |
| Core bridge | Bounded typed request/result, lifecycle, permission checks, presence, synthetic Keystore demo, scoped SAF and streaming | App-specific authorization; temporary handles, no general encrypted vault, broad storage grant or arbitrary file access |
| Media | Capabilities, picker, supported metadata and preview thumbnails, external-camera thumbnail, explicit haptic/clipboard write, bounded synthetic codec/audio/state tests | Capability != actual hardware performance; no full capture/video editor/playback framework, no background clipboard read |
| Data | Unencrypted preferences/SQLite KV, bounded HTTPS GET/cache, text share and permission-aware notifications | No production encrypted data, generic upload, background sync or account access |
| Host | Integrated Java adapter routing core/media/data; Blood typed response validation | One in-flight primary operation; no automatic native wake; no proof of complete all-module NativeActivity lifecycle |
| Native UI baseline | Real Blood Scene/Surface, pinned Vulkan C23 host, synthetic controls and explicit Android dialog/toast | Visual/touch/font/rotation/frame pacing required; general pinned-host IME, system Back and TalkBack gaps; no software/alternate shader renderer |
| Optional UI-host follow-up | Isolated commit/Back routing, virtual node provider, per-connection IME fencing and own-view test source | Separate candidate, not verified baseline or physical runtime. Predictive Back, full composition and TalkBack/Switch Access acceptance outstanding |
| Data-extended / media-scoped-experimental | Optional bounded building blocks and fixture-focused prototypes | Not enabled in default host; explicit consent/lifecycle/provider checks and security review required before real use |
| Testing | Host and Blood VM tests, Android Java/D8 gates, selected native probe and synthetic device tests | Compile/dispatch success != actual UI; no universal OEM coverage, no blanket performance or privacy certification |
| Release tooling | Source/manifest validation and upgrade compatibility checks, independent consumer and CI plan | No automatic publishing, distribution signing key, fresh reproducible full-app APK or complete physical matrix proof |

No claim of production encryption, SDK stability, biometric security certification, hardware acceleration performance, or complete feature parity with existing Android SDKs. Optional experiments should remain segregated from the supported baseline until independently verified.

See [API guide](API-GUIDE.md), [Testing](TESTING.md), and package-specific README files for exact operation contracts.
