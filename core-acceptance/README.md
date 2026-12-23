# Core acceptance evidence 48–77
Scope: exact production guard classes and synthetic inputs, no user device/files. Matrix runtime proof remains separate. `tests/run-guards.sh` compiles production classes under blood-sdk-160/diagnostic/src and the isolated changed MediaPolicy/RedactionReason. 144 assertions pass. Camera regression 916 new assertions and 960 preexisting media policy assertions pass.

| ID | Evidence | Remaining |
|---|---|---|
|48|RequestGate duplicate same active ID rejected; pending original preserved|Runtime RouterLane probe available, no phone run here|
|49|Completed IDs consumed and stale finish not accepted against later active ID|Runtime probe unrun|
|50|4096 accepted / 4097 rejected by actual Route|Runtime probe unrun|
|51|Exact strict UTF8 decoder primitive rejects invalid sequences; source uses it before JSONObject|Malformed Android JSON runtime probe unrun|
|52|Production Blood decoder test source rejects stale/invalid kind or lifecycle; prior host VM log 18/18 includes core fixture baseline|No new linked malformed-result corpus executed|
|53|RequestGate second active operation busy|Runtime RouterLane unrun|
|54|Gate consumes cancellation and primary terminal exactly once|Actual service cancellation and terminal response unrun|
|55|Wrong target/wrong lane busy, primary unaffected|Actual service cancellation unrun|
|56|Actual TransferBudget/ResponseQueue full capacity and reserved terminal, no eviction|Full Android router stress run unverified|
|57|Actual RequestFence/ResumeSlot tests and source deferred-resume logic|Physical pause/resume unrun|
|58|Source checkPermission and permission callback rationale; no automatic grant|Requires denial/retry on Android|
|59|Allowlist rejects broad permissions; manifest declaration check source|Actual undeclared path available in conditional diagnostic|
|60|Actual CoreContract notification null on API30/31/32 and allowed 33|API30 Android device unrun|
|61|RequestFence cancel does not accept old callback; source canceled result returns before URI parse|Actual picker canceled unrun|
|62|Scope/StreamBudget guards only|Chosen real dummy file read and EOF unrun|
|63|Distinct opaque handles in actual registry|Actual multi-select unrun|
|64|Actual registry nested ancestry and folder mode|Provider enumeration unrun|
|65|Actual writable parent child and single-use write guard|Provider fresh creation unrun|
|66|Actual registry denies read-only write|Android stream denial unrun|
|67|Actual registry limits, recursive release, StreamBudget terminal|Android stream/descriptor proof unrun|
|68|Session starts unauthorized; clear invalidates; presence source fails closed|Biometric dialog cancellation unrun|
|69|SessionWindow exact expiry/non-renewal and clear|Android lock and Keystore denial unrun|
|70|Actual queue byte zeroization; source redacts before pause|Physical lifecycle unrun|
|71|Exact RequestFence stale callback guard|Android rotation during picker unrun|
|72|New registry refuses old tokens; request IDs retained across clear within instance only|Actual process restart/native consumer fencing unrun|
|73|Media fence/slot guard; source locks and discards on screen off|Real screen-off unrun|
|74|Missing initial camera callback timeout found; patch adds 120s main-thread deadline with exact-generation consume and callback/cancel clearing, 916 tests|Real camera timeout/scheduling remains unrun|
|75|Source rejects null intent/bitmap and oversized preview, slot/fence only tested|OEM RESULT_OK with missing bitmap fixture unrun|
|76|Actual CommitToken canceled/deadline publication reject; StreamBudget abort; source fences worker result on stop/invalidate|Actual pause during slow IO unrun|
|77|Fixed redaction and actual queue zeroization; source manifest backup false, cleartext false; diagnostic report static categories|Independent packaged-content scan + real Android privacy check remain separate|

The patch folder holds three isolated proposed source files, not the shared diagnostic checkout. Integrator/media owner applies them after merging with other changes; compile exact merged source before packaging. Camera timeout does not dismiss external system camera UI or request camera permission, only releases SDK's pending request and rejects its late result. No test here guarantees Android runtime, provider safety, or production security.
