# Benchmarks and build footprint

Performance measurements here are intentionally narrow. The Blood language is early-stage; this Android adapter kit does not establish that Blood apps are faster, smaller or more battery-efficient than Kotlin, Java, Rust or any other framework.

## Measured host workload

A synthetic JVM RequestGate / ResponseQueue benchmark exercises bounded routing/result delivery and invariants, without Android callbacks, storage, rendering, sensors or device hardware.

| Metric | Observation |
|---|---:|
| Batches | 20 |
| Operations per batch | 1,500 |
| Assertions across run | 120,027 |
| Median batch-average time per operation | 142.924 µs |
| p95 batch-average time per operation | 289.207 µs |

These are **batch-average quantiles** from a shared Linux development host; they are not per-request latency percentiles, a phone measurement, or production load throughput. Do not compare them with other machines without controlling CPU, JDK, workload and sampling. Reproduce from the SDK root:

```sh
bash release-acceptance/tests/run_reliability.sh "$PWD" /tmp/blood-sdk-bench
```

The output `reliability-result.json` records the scope, number of trials, assertions and timings. Host timing varies. Benchmark correctness and bounded behavior before speed.

## Native build artifacts

Historical development artifacts (not an app-size claim for every SDK consumer):

| Artifact | Size / result |
|---|---|
| Minimal signed ARM64 Hello fixture, API30 min / API35 target | 106,973 bytes (roughly 104 KiB) |
| Signed 0.3.1 diagnostic, containing synthetic test code and native libraries | 1,602,097 bytes (roughly 1.53 MiB) |
| Two fresh pinned unsigned Hello builds, after normalizing ZIP timestamps and modes | Byte-identical aligned APKs |

Reproducibility fixture SHA-256: `f0abbc413c49d4d7b4a8120f2ecc2a38ba860ae5ae3d9c23801e625083e45bf6`. Both builds used separate fresh project directories and matching manifest, DEX, resources and native ARM64 library bytes. Before the ZIP fix, member hashes matched but APK hashes differed. The deterministic recipe normalizes generated library/DEX ZIP metadata before official zipalign. This verifies the observed unsigned fixture on one pinned host, not signed production APKs, full SDK/app builds on different systems, or bit-for-bit reproducibility across toolchains.

## Device performance still to measure

Do not infer startup, RAM, CPU, FPS, energy consumption or launch speed from successful builds, the diagnostic counts, synthetic SHA-256 timing, or the host synthetic workload. No representative real-device end-to-end performance comparison has been completed for this SDK.

Suggested reproducible protocol on an explicitly authorized dedicated test device:
1. Pin source commit/compiler/toolchain, app data/fixtures, OS build, ABI, page size and thermal/power conditions.
2. Compare identical behavior and app/UI workloads against the chosen baseline, not unrelated apps.
3. Measure APK bytes, cold/warm launch (at least 10 runs), process memory (PSS), sustained CPU and frame timing/jank using actual Android traces; retain median/p95 and sample count.
4. Run the same fixed-duration offline/network/media workloads; account for permissions, hardware codec/GPU differences and thermal throttling. Verify correctness, cleanup, cancellation and crashes.
5. Measure energy over matched sustained workloads, not an instantaneous battery/thermal observer. Record any missing instrumentation as SKIP.

Use the SDK's `testing/` and optional `toolkit-acceptance/` tooling for fixture parsing and authorized-device orchestration. Actual metrics, traces, comparisons and full regression rows require the real target, not synthetic outputs. See also the Android [benchmarking overview](https://developer.android.com/topic/performance/benchmarking/benchmarking-overview) and [Perfetto documentation](https://perfetto.dev/docs/).
