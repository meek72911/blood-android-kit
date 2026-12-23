# Private Android acceptance

**Status** All Android runtime checks below require an authorized disposable device. Host results cover compilation and the lifecycle guard only. Do not use real documents, passwords or production signers.

## Environment

Use an ARM64 API 30 device, current patched Android and an alternative OEM. Record package digest, approved signer, build label, OS API and patch, OEM, test ID, expected and observed behavior, redacted evidence path, limitations and owner. Verify the exact binary against the independent build record first. Install only with owner approval on an empty test profile. Do not uninstall, clear data or change enrollment on a personal device. New test builds use disposable signing keys, so they do not demonstrate a same-signer upgrade.

## Vault

1. Confirm the app requests only USE_BIOMETRIC. With the default settings and no enrolled strong biometric the app should refuse the operation. Credential support requires explicit opt-in. Use a test profile already enrolled for subsequent tests.
2. Choose **Import fixture as A**. Reject the request, then cancel it. Repeating import should still be possible. Approve once. Read the reported backing for key A. API 30 distinguishes hardware from no hardware reported. API 31+ can distinguish StrongBox, trusted environment, software and unknown. By default the demo reports backing without requiring a hardware level.
3. Choose **Open and verify A**. A new system prompt must appear. After approval the app checks the fixture bytes and metadata against the built-in synthetic values, then locks. Import again must refuse to overwrite.
4. Enter a disposable 12–128 character printable ASCII passphrase. Choose **Export A to private backup**. Verify another prompt names the source and destination. Approve. The app checks the password-protected copy before publishing it. This private copy stays in app storage. Use the separate portable export below for a fresh installation.
5. Use a different valid-length disposable passphrase for **Restore private backup as B**. Approve and expect failure. Verify A again, then enter the correct passphrase, restore and approve. Cancel at the verified preview and check that B does not exist. Retry and approve the second prompt, which decrypts the candidate with B before publishing it. Check B's security level, select **Open and verify B**, approve and confirm the bytes and metadata match. B uses a separate Keystore alias. Repeat restore must refuse to replace B.
6. Before approval, rotate, background, wait more than 60 seconds, or cancel. Each invalidates the request. Retry from locked state. Repeat with interruption while saving. After publication begins cancellation cannot undo a commit. Expect an intact copy or an empty destination. Check original A again.
7. Check screenshots, recents, external display, TalkBack, large fonts and keyboard behavior. Look for test markers in logcat, clipboard, notifications and caches using authorized diagnostics only. The APK intentionally contains the public fixture. The backup password must never appear there. FLAG_SECURE and input hints cannot guarantee OS, keyboard or accessibility-service behavior.
8. On a separate disposable profile, after step 4, test invalidation by changing biometric enrollment with explicit authorization. A missing or invalidated key must never trigger automatic replacement for existing ciphertext. Restore to an empty B with the passphrase where supported. A missing passphrase and an invalidated key can mean permanent loss.

### Portable recovery and local reset

1. Start with a verified A. Choose **Choose new destination** in the portable section. Pick a new local file on a trusted, disposable provider. Enter a disposable printable ASCII passphrase *after* returning from the picker. Tap **Export A to selected file**. Confirm the operation and provider, then authorize. Expect read-back verification. The app verifies recovery in memory before writing and compares the encrypted bytes after writing. The source and private backup remain untouched. No new storage permission is required.
2. Repeat with cancellation, backgrounding, rotation, mismatched actions, revoked grants, provider failure and selection older than 60 seconds. No sensitive action may continue on a stale selection. The picker itself may create an empty placeholder before the prompt. Interrupted writes can leave a partial encrypted file. The app never silently deletes a selected document. Use only the exact backup that passed verification.
3. On a second authorized test profile with no existing records or test aliases, make a verified copy available locally. Use **Choose existing backup**, enter the original disposable passphrase after selection, tap **Restore selected backup as B**, approve, inspect the verified preview, confirm and approve again. Expect the app to seal using the new B key, compare recovered bytes and metadata with the public fixture after a fresh authenticated decrypt, then publish a create-only record. Confirm **Open and verify B** succeeds with a new prompt. A retried restore must report a conflict. Test wrong passphrases, truncated, changed, oversized and unrelated synthetic files in separate empty slots. B must remain absent on failure and the external backup must remain intact.
4. Choose **Show local diagnostics**. Confirm API, StrongBox feature, biometric readiness and occupied slot count. No filenames, passphrases, URIs or individual identifiers belong in the report. Nothing is uploaded. Select **Erase all local test slots and keys**, then cancel at the confirmation and at the system prompt in separate runs. Recheck the originals. Approve only on the disposable profile. The active source record must authenticate before deletion. Verify zero occupied slots and a still-readable external test copy. Deletion of individual files and aliases is sequential. An interrupted purge can be partial. A damaged or inaccessible authorization record can prevent in-app reset. This is logical deletion of known slots, with no guarantee of physical erasure or removal of orphaned encrypted staging files.
5. On a separate empty test profile, enable **Allow device credential** before creating a new key. Test credential authorization and fresh prompts. Enrollment changes may leave a key usable under this policy. Unchecking the box restricts subsequent prompts to strong biometric without changing an existing key. Existing biometric-only keys never gain credential support. A cancelled creation can leave an unused alias, in which case retry with the original options. Any OS that pauses the activity during credential UI will cancel the operation. Report this as unsupported behavior on that device.
6. On API 31+ hardware with the StrongBox feature, select **Require verified StrongBox**. Check the actual per-key report, then test a non-StrongBox alias and unsupported configurations. Expect refusal instead of an automatic fallback. API 30 cannot report the specific hardware type through this interface, so the option stays disabled. See [Android Keystore guidance](https://developer.android.com/privacy-and-security/keystore).

The picker requests local-only access and the app retains no persistent URI grant. A selected provider controls its storage and can retain encrypted copies. Choose a trusted one. The demo requires a known nonzero input size and accepts at most 1,024 bytes for this fixed synthetic backup and requires an empty, seekable, syncable output supporting read-back. A stalled external provider may occupy the worker despite cancellation. The worker accepts one queued task. More requests should fail with a busy message. Cancellation of provider calls runs off the UI thread. The lifecycle guard prevents a stale request from beginning publication but cannot reverse a started write. The 60-second operation budget includes both recovery prompts. Device behavior, OEM-specific prompts, cross-profile recovery and provider behavior are **NOT_RUN** until observed.

## Calculator

Confirm no permissions and no authentication prompts. Check 2 + 3, fractional multiplication, negative inputs, division by zero, blank input and oversized inputs. Results should be 5, a decimal, a signed number or a clear input error as appropriate. Division uses DECIMAL64 precision. No history is retained.

## JVM lifecycle test

From the repository root with a JDK, use a new output directory.

```sh
out=$(mktemp -d)
javac -d "$out" shield/android/vault/Operation.java shield/android/tests/OperationTest.java
java -cp "$out" local.shield.OperationTest
```

The [Android auth-per-use guidance](https://developer.android.com/identity/sign-in/biometric-auth#auth-per-use-keys) describes the Keystore authorization mechanism. This app binds the immutable action and exact in-memory input to the prompt callback. The Keystore authorizes the cipher operation. It does not independently attest UI labels or protect against a malicious host.

## Files

Use only a synthetic recipient app in an authorized disposable profile. See [Android secure file sharing](https://developer.android.com/training/secure-file-sharing). The app has no broad storage access or network permission. The platform picker may itself expose external providers. Use a local provider.

1. Place the supplied `shield/android/tests/fixture.txt` on the test device. Pick it via **Check fixture.txt**. Only the exact file including its final LF should match. Try cancellation, a shorter file and a longer file. The app reads at most 36 bytes, closes the stream and does not persist access. A stalled external provider can occupy the single reader until it returns.
2. Select **Share built-in fixture** and cancel. No permission should be issued. Repeat, confirm the exact approved recipient package and activity, and inspect EXTRA_STREAM and ClipData in the recipient. Only the built-in text is shared, regardless of the picker selection.
3. Verify one successful read, a denied second open and denied writes. Try a different recipient UID. A new grant invalidates the previous one. Wait at least 60 seconds or select **Revoke outstanding access** before opening. Expect rejection. A recipient can preserve or retransmit what it already opened. A recipient that prefetches the stream may consume the only read.
4. Killing the provider process discards outstanding in-memory grants. The OS grant may outlast the process but the provider must still refuse to serve the content. The binding is to Android UID, so shared-UID packages are a single principal. No recipient signature allowlist is provided. The URI expiry check uses elapsed time, even if the cleanup callback is delayed by sleep.

Run the host lease tests with `javac -d "$out" shield/android/files/Lease.java shield/android/tests/LeaseTest.java` and `java -cp "$out" local.shield.LeaseTest`. This tests the lease state machine without exercising Android's URI grant or Binder code.

## Fictional finance

On a disposable test profile tap the fixed 15-point demo action. Cancel, rotate, background and time out in separate runs. No success should appear. Approve once, confirm the local-only result, then retry and require a new prompt. Disable connectivity throughout. No bank, backend or funds are involved. A trusted remote verifier, device enrollment and replay controls across restarts remain outside this demo.

## Dashboard

Check all four embedded activities from Dashboard in a separate profile. Confirm only the launcher is exported and the provider authority is local.shield.dashboard.fixture. The dashboard shares a sandbox with its embedded activities. Compare the separate Files and Vault installations for isolation. Run the five-sample software benchmark after a cold launch and once warm. Report API, hardware category and timings separately from elapsed time waiting for a user prompt.
