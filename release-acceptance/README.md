# Blood Android SDK release engineering gates — checks 155–160

Private desktop/cloud-only release tooling, not a production/security certification or Android app. No network/account/device access, signing key access, automatic installs, downgrade, wipe or public publication. Device ReleaseLane only reads its own app metadata and synthetic timing; all host/release proofs remain distinct.

## Run on a trusted local build host
Set official pinned compiler (Blood v0.0.19 #5e13f0cd), Android SDK platform35 plus build-tools35.0.0, NDK r27c, JDK17 or 21, Python3. Use official checksums. The code does not fetch/install toolchains or access credentials.

    python3 -m unittest discover -s tests -p test_release.py -v
    BLOOD=/path/to/pinned/blood bash consumer/run.sh /path/to/sdk ./proof
    bash tests/run_reliability.sh /path/to/sdk ./proof
    ANDROID_HOME=/path/to/sdk BUILD_TOOLS_DIR=/path/to/build-tools/35.0.0 \
      python3 release_checks.py --root /path/to/sdk --archive /path/to/source.zip \
      --baseline-apk /path/to/approved-older.apk --candidate-apk /path/to/candidate.apk \
      --evidence-dir ./proof

Produces machine-readable release-evidence.json (checks 155–160), SPDX-2.3 source/build prerequisite inventory, and scoped proof logs. Baseline/candidate are optional; no signing key is required to verify APK signature metadata and compatibility. Do not share private documents, signing passwords or raw device logs. The scanner only accesses the explicit source ZIP and chosen APKs, not all files on your machine.

## Acceptance and remaining gates
- **155** Canonical archive comparison is an actual byte-for-byte reproducibility check over identical verified payloads, normalized timestamps/modes and sorted members, independent input order. It is not a fresh Android build. Pass full fixture rebuild only with two explicitly approved independent pinned builds, exact unsigned APK comparison, and artifact-member hashes. Opt-in: add --fresh-build (runs two fresh Hello projects with trusted existing local tools, NO sign/install). Current task did not launch those heavy rebuilds. Full-app signed reproducibility and toolchain trust remain separate.
- **156** Validate every archived SHA-256; reject traversal, duplicate/symlink/nonregular members, nested archives, build/cache/key/password artifacts, known PEM/credential signatures, embedded JKS magic and expansion over bounds. Do not print matched bytes. Produce SPDX-2.3 inventory of each source member, local package manifests, identified upstream MIT reference, and exact external pinned build prerequisites. Licensing source notice: original code remains private with distribution license not chosen. The experimental source audit gate can pass; this is not an exhaustive transitive dependency SBOM, secret/vulnerability scanner, legal advice or public-release approval. A public release requires complete binary dependency/SCA, independent license review and owner-selected license.
- **157** Verify both chosen APKs offline via apksigner, APK badging, ZIP integrity, 16 KiB ZIP and real ELF LOAD alignment; package, ABI/minApi, current signing digest and strictly increasing version code must match policy. No private signing key access. No automated downgrade, uninstall, data wipe or signing rotation. If incompatible, stop. Rollback means issue a newer same-signature APK carrying a deliberately backward-compatible code change only after non-destructive schema/data migration and encrypted backup validation on dedicated dummy-device tests. Do not infer data migration from static metadata; this row is partial until actual safe update/rollback is tested.
- **158** CI matrix plan contains two pinned Linux/JDK lanes and six explicit dedicated Android API/OEM/page-size lanes. View plan with python3 ci/run_matrix.py. Local/external CI can call it with --execute-host --sdk-root PATH --archive PATH --output PATH --jdk17 PATH --jdk21 PATH (requires preinstalled trusted tools; no remote CI or device actions). Each host lane runs doctor, existing unified host/Blood/Java gates, release unit tests, synthetic consumer and reliability tests. Add --fresh-build only when explicitly approved. Physical matrix runner/remote CI not executed here; releaseReady remains false, all required jobs and independent review must pass.
- **159** Independent synthetic catalog package is separate from the SDK and uses actual public typed core/media/data/host-error wrappers. Type-check and VM tests exercise stale IDs, wrong lane, host rejection and safe media/data response handling. No network or private documents. This is not a independent file-manager consumer or prior sample application migration or device integration.
- **160** JVM synthetic RequestGate/ResponseQueue batch times and invariants are real host measurements (not phone CPU/FPS/battery). Release source security policy, archive checks and independent consumer reviewed separately. Actual long-duration Android reliability/performance, SDK/API device behavior, app-specific encrypted storage, provider faults, cancellation, memory/ANR, security threat review and independent approval remain required. No conversion of synthetic assertions into physical device checks.

## Release gate semantics
PASS only scope-specific gate with actual evidence, SKIP means host/partial/unverified requirement remains, FAIL means evidence or policy failure. NOT_IMPLEMENTED means no path. The integrated Android diagnostic reports process-heavy checks as SKIP instead of fabricating phone pass. A release cannot be called production-ready with missing or skipped required checks.

## Sources/attribution
Original project tooling; no third-party source copied beyond SDK being audited. Existing SDK upstream Blood reference MIT notices must be retained. SPDX metadata dataLicense describes inventory JSON, not the source license. SDK/NDK/JDK/Python not bundled.
Official references:
- https://spdx.dev/learn/overview/
- https://developer.android.com/studio/publish/app-signing
- https://developer.android.com/guide/practices/page-sizes
- https://developer.android.com/studio/test/managed-devices
