# Licenses and attribution

Original Blood Android Kit integration, adapter and tooling source in this repository is distributed under the [MIT License](../LICENSE). This is an independent project and is not affiliated with or endorsed by Anomaly, OpenAI, Google or the Android project.

Reused upstream Blood v0.0.19 C23 NativeActivity/Vulkan renderer and UI host code is MIT-licensed; original copyright/license text remains preserved in the corresponding vendored source locations (for example [host/upstream-ui/LICENSE-BLOOD.txt](../host/upstream-ui/LICENSE-BLOOD.txt) and [ui-acceptance/LICENSE-BLOOD.txt](../ui-acceptance/LICENSE-BLOOD.txt)). Do not remove those notices. The official Blood compiler and pinned external packages must be obtained from upstream; their licensing and attribution remain governed by the original distributions.

Rune Android documentation provided architectural reference for scoped storage/presence/Keystore patterns, not copied source. SDK/NDK tools, platform libraries, JDK, Android emulator images and Google system components are not bundled and must be obtained under their original terms. Third-party names are descriptive; no affiliation implied.

## Primary technical references

- [Anomaly Blood](https://github.com/anomalyco/blood) and [release distributions](https://github.com/anomalyco/blood/releases)
- [Blood Android targets](https://github.com/anomalyco/blood/blob/dev/docs/targets.md)
- [Upstream mobile capability proposal](https://github.com/anomalyco/blood/issues/1356)
- [Rune Android host documentation](https://github.com/anomalyco/rune/blob/dev/ANDROID.md)
- [Android SDK tools](https://developer.android.com/tools), [NDK](https://developer.android.com/ndk), [build conventions](https://developer.android.com/build)
- [Storage Access Framework](https://developer.android.com/training/data-storage/shared/documents-files)
- [Android Keystore](https://developer.android.com/privacy-and-security/keystore)
- [Android app signing](https://developer.android.com/studio/publish/app-signing)
- [16 KiB page size alignment](https://developer.android.com/guide/practices/page-sizes)
- [Android testing/performance overview](https://developer.android.com/topic/performance/benchmarking/benchmarking-overview)

Retain relevant notices when redistributing. The source inventory is not an exhaustive security or legal audit.
