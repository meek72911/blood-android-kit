# Vault and optional encrypted rows

Experimental, offline, synthetic data only. Minimum API 30, target API 35. Include
`src/Vault.java` for vaults. Add `database/EncryptedRows.java` only for encrypted
row payloads. Neither adds manifest permissions. The demo host handles biometric
authorization. Use a dedicated worker and private internal storage. Avoid logging
provider errors, app paths, request data and database exceptions.

## Contracts

* The trusted host generates an opaque slot and independent Android Keystore AES-256
  key. Use per-operation authentication for reads and writes. Never reconstruct a
  missing key over an existing slot. Keep alias, expected record identity and action
  fixed throughout the prompt. A compromised host can access authorized plaintext.
* For import obtain a fresh AES/GCM/NoPadding encryptor initialized by the provider
  with the appropriate key and a fresh IV. Authorize via CryptoObject. Call
  `Vault.seal(cipher, metadata, data)` or `Vault.importStream(cipher, metadata, input)`.
  The caller closes the input. Discard the cipher after one attempt. A stream
  consumes at most 8 MiB plus one overflow byte, using 32 KiB reads. The encrypted
  result and provider buffers are held in memory. Larger documents require the optional streaming extension below.
* Pass only vault-produced bytes and an opaque app-generated path under
  `getNoBackupFilesDir()` to `publish`. Never use metadata as a filename.
  This is create-only. A synced staging file is read back and compared before
  an atomic no-replace rename through the public NDK API 30 renameat2.
  Build with ANDROID_NDK_HOME set to r27c and sh shield/native/publish.sh android.
  Package libshield_publish.so alongside the ARM64 policy library. Linux host
  tests use the same C source via sh native/publish.sh host OUTPUT_DIRECTORY
  with an absolute output path. File publication verifies format and byte equality.
  It cannot verify authentication without another authorized read. The operation
  fails closed on incompatible filesystems. The directory entry is
  not explicitly fsynced. After interruption inspect and authenticate both slots
  before resuming. At exclusive startup remove stale encrypted .shield-*.part files
  only after checking which complete generations survived. A failed cleanup can
  leave a private staging file. Preserve the original. Hosts enforce total disk
  and generation quotas. The sample has three fixed slots.
* For read use `read`, then `decrypt(key, bytes)` to prepare a fresh prompt.
  Pass the exact returned authorized cipher and unchanged bytes to `open`.
  Compare authenticated metadata with the intended identity before using data.
  Metadata is opaque to the SDK. Use a distinct key per logical object or embed
  and check an expected ID. Valid older versions can be replayed. Require a
  separate trusted version source if freshness matters.
* Close each Document with try-with-resources. Never mutate its arrays during
  export. Wipe caller-owned passwords, plaintext and metadata in finally.
  Provider internals, runtime copies, keyboards and flash cannot be guaranteed erased.
  Clear pending references and cancel prompts when backgrounded. An interrupt
  request can race with commit. The host serializes cancellation and publication.
* To rotate or recover, after a fresh export approval call `backup(doc, password)`,
  then `recover` and compare the entire document before saving the encrypted copy.
  Protect a high-entropy recovery passphrase separately. Length alone does not
  prevent offline guessing. For restore, authenticate the backup with `recover`
  in memory, confirm its contents and target, then seal to a fresh slot and key.
  Reopen with that key and compare bytes and metadata. On failure keep the old
  slot, old key and backup. Never auto-retire keys. For user-approved deletion
  call `deleteConfirmed(file, expectedEnvelope)` only under exclusive app ownership.
  It compares the selected bytes and unlinks the file. Backups and shared copies
  survive. The demo deliberately keeps the backup local. Moving ciphertext across
  devices requires a host transport and separate device verification.
* Security failures raise GeneralSecurityException. Filesystem and input failures
  raise IOException or platform exceptions. Never retry with weaker settings.
  Treat unsupported versions as read failures and preserve bytes until an approved
  migration exists. Format upgrades beyond v1 have no reader yet.

## Wire format

Big-endian. The entire header is GCM additional authenticated data. BSR followed
by byte 1 and a 12-byte IV identifies a local record. BSB followed by byte 1,
16 random salt bytes and a 12-byte IV identifies a portable backup. The body
is AES-GCM ciphertext plus a 16-byte tag over the encrypted representation of
a 4-byte metadata length, up to 4096 metadata bytes and up to 8 MiB of data.
The body is released only after tag verification. A backup derives 256 bits
using [PBKDF2WithHmacSHA256](https://developer.android.com/reference/javax/crypto/SecretKeyFactory),
600000 iterations, 12–128 printable ASCII characters, no normalization.
The header leaks format and total size. The host filesystem can reveal timestamps.

## SQLite

Use a separate row key namespace. Create 32 lowercase hexadecimal slot names
from random 128-bit IDs. Pass a new authorized encryptor and payload to
`EncryptedRows.append`. To read, call `prepare(slot,key)`, authenticate its
cipher, then `finish(authorizedCipher)` exactly once. Cancel the pending object
on lifecycle changes. Close returned documents and the database. The encrypted
metadata must match the requested slot. Serialize user metadata in the payload.
A row fits 256 KiB. The v2 schema adds a 256-row insertion limit without dropping
v1 data. Oversized legacy collections require explicit migration. SQLite failures
abort writes. Never recreate over a damaged database. Verify separate per-row
backups with the vault recovery API and migrate into fresh slots on failure.

SQLite schema, row counts, opaque IDs, timing and payload sizes remain visible.
Generic SDK SQLite is unchanged. This module has no automatic database-wide
recovery, password reset, rollback protection or full-file database encryption.
Use independent assessment before real use.

## Reproduce

From the SDK root with JDK 21, Python 3 and Python cryptography 50.0.0 available:

    ANDROID_JAR="$ANDROID_HOME/platforms/android-35/android.jar" ./shield/vault/test/run.sh

The script uses temporary output. Expected results are 46 JVM assertions and 12 rotation checks with
software keys and a 128 MiB heap, one Java-to-Python backup check, seven SQL
checks using the adapter's SQL on Python SQLite, and API compilation if configured.
Test-only passphrases are fixtures. Timings are single observations, including JVM
warm-up and provider costs. No Android database execution is implied.

On disposable devices repeat fresh import, cancellation, interrupted publication,
wrong password, backup recovery on another installation, full storage and key
loss. Check file integrity and absence of clear markers after force-stop and reboot.
For database tests repeat v1 upgrade, full quota, process death during append and
corrupt DB open. Check a swapped row fails after authorization, a canceled Pending
cannot finish, and original bytes remain recoverable. Keep phone evidence separate.

## Preview 2 rotation

`VaultRotation(original, recovery, destination, oldKey, newKey)` takes an existing
v1 record, matching saved v1 backup, unused slot and two distinct key handles.
The host guarantees fresh aliases and purpose-specific keys. Read `prompt()`,
authorize its exact cipher, call `approveSource(result)`, repeat for
`approveEncryption(result, password)`, then repeat for
`verifyAndPublish(result, password)`. The first approved decryptor is retained
through the second prompt. Devices may invalidate it. Abort and preserve the old
generation on errors. Call close on cancellation, lifecycle transition or timeout.
Use a private worker and serialize commits with cancellation. Verification checks
content, metadata, both input snapshots and the new key before create-only
publication. Reopen from disk through a fresh authorization before selecting the
new generation. A rollback selects the preserved previous slot. No automatic
deletion or protection against malicious rollback. This API does not add demo UI.

## Preview 2 optional large recovery

Use `stream/LargeVault.java` with the base vault and [Tink Android](https://developers.google.com/tink/setup/java)
1.24.0, Apache-2.0. This extension is separate from the reference APKs.
Retrieve [the pinned Maven Central artifact](https://repo.maven.apache.org/maven2/com/google/crypto/tink/tink-android/1.24.0/tink-android-1.24.0.jar)
into a private tools directory outside this project. Test using absolute paths:

    export TINK_JAR=/path/to/tink-android-1.24.0.jar
    export ANDROID_JAR="$ANDROID_HOME/platforms/android-35/android.jar"
    sh shield/vault/test/run.sh

The script verifies SHA-256
`86ff5d879d4ac5e827ae3974c90fce1a25e7c2698538af833ed824efbfe4c06e`.
Use Linux, JDK 21 and Python 3.11+ for fault tests. Allow at least 200 MiB of scratch.
The tool does not download dependencies. No Tink binary is redistributed.

* For each operation use a new per-use prompt. Use a device-key namespace
  dedicated to large files. Never pass a large-file key envelope to generic
  user-display or sharing code. Use `create(input, metadata, approvedEncryptor, slot)`.
  To read, authorize `decrypt(deviceKey, slot)` and pass that same cipher to
  `matches(slot, result, metadata, expectedInput)` or
  `backup(slot, result, password, portableFile)`. Call
  `restore(portableFile, password, approvedNewEncryptor, newSlot)` under another
  device key. Validate with matches before switching. The caller closes input
  streams, wipes passwords and keeps the original. There is no plaintext export.
* Each BSL v1 file stores magic BSL followed by byte 1, a big-endian 32-bit
  length capped at 8192 bytes, a v1 Vault envelope protecting metadata and the Tink
  keyset, then a [Tink Streaming AEAD](https://developers.google.com/tink/streaming-aead)
  AES128_GCM_HKDF_1MB stream using the exact envelope as associated data.
  The extension uses Tink's explicit secret-key serialization access exclusively
  in memory. A backup re-encrypts the stream under the source streaming key and
  a new passphrase-protected envelope. A leaked backup passphrase therefore
  exposes that generation's data key. Restore generates an independent keyset.
  Do not reuse keys with other features. Tink registration affects the host
  registry. Java and Tink copies cannot be guaranteed erased.
* Limit is 1 GiB plaintext per file. Application buffers use 32 KiB reads plus
  Tink segment buffers. Transfers verify to EOF and read back the complete
  encrypted stage, comparing plaintext digests in memory before publication.
  Use only an exclusive, private working directory. Interrupted processes can
  leave encrypted .shield-large-*.part files. Never promote a leftover stage.
  Check final slots, preserve rollback generations and remove orphan stages only
  after excluding concurrent writers. Same rename and power-loss limits as
  base publication. Device security, desugaring, DEX inclusion and performance of
  this optional extension require integration testing.
