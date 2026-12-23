# Testing and limits

After the [build setup](README.md), use a new empty directory. For full coverage first set TINK_JAR to the pinned local [Tink artifact](vault/README.md). Without it the host suite skips streaming and the optional DEX command requires it.

```sh
set -e
./blood-android shield test
sh shield/auto-host.sh
sh shield/optional-dex.sh
out=$(mktemp -d)
for app in calculator files finance vault dashboard autotest4; do
  ./blood-android shield build "$app" "$out" > "$out/$app.json"
done
python3 -B shield/acceptance.py "$out"
```

The acceptance runner expects receipts from your own trusted builds. It rejects an altered APK, incorrect signer, digest and mismatched app. Tests use synthetic data, disposable keys and a local TLS server. No device, cloud account or live trust provider is required.

## Observed coverage

The source candidate passed 176 local host checks with streaming enabled and 23 separate CLI checks. Host coverage comprised 7 policy, 14 service model, 8 archive, 84 vault, 28 network including 5 loopback, 9 JNI, 10 lifecycle, 6 approval, 9 lease and 1 Blood VM checks. The separate automatic host runner overlaps these groups. Host results cannot establish hardware-backed keys, Android UI behavior or real network authorization.

One owner-reported ARM64 Android API 37 run of Auto Test 4.0-test completed 41 entries in 4.017 seconds. **33 of 33 executed checks passed**, zero failed, six were skipped and two were unimplemented. This applies only to that diagnostic build. It does not cover every reference APK, Android version or future rebuild.

| Selected operation | Elapsed on that run |
|---|---:|
| Private ciphertext publication | 11 ms |
| Existing file preserved | 2 ms |
| Software rotation with rollback copies | 1,680 ms |
| Password backup recovery | 1,038 ms |
| Wrong password rejection | 1,106 ms |

These single-run measurements include fixture work. They cannot predict app startup, battery use or production throughput. Password derivation is deliberately costly. Keep work off the main thread and benchmark representative payloads on target devices.

In autotest4 select **Start Test** for the offline suite. **Copy log** copies a bounded report. Review before sharing. The six skipped paths require individual verification of biometric authorization, StrongBox availability and per-key backing, credential or action confirmation, second-device recovery, recipient grant expiry and screen capture or accessibility. Follow [the device guide](android/DEVICE-TESTS.md) on authorized disposable profiles. Leave unsupported tests skipped. Live attestation and account services plus online TLS and remote authorization are unimplemented in the offline apps.

## Control mapping

Of 24 MASVS control identifiers, 21 are partial, two are outside the offline example scope and one is untested. This engineering checklist conveys no certification.

| Group | Partial | Other | Remaining work |
|---|---|---|---|
| STORAGE | 1, 2 | | Inspect app stores, backups, caches and logs |
| CRYPTO | 1, 2 | | Independent format review and hardware rotation |
| AUTH | 1, 2, 3 | | Prompts, invalidation, account binding and replay tests |
| NETWORK | 1 | 2 inapplicable without endpoints | Review endpoint identity and rotation when added |
| PLATFORM | 1, 3 | 2 inapplicable without WebView | Test recipients, display and accessibility |
| CODE | 1–4 | | Review dependencies, release pipeline, input handling and updates |
| RESILIENCE | 1–3 | 4 untested | Authorized lab and release review |
| PRIVACY | 1–4 | | Host data inventory, disclosures, consent and deletion |
