# Media/device 113–134: implemented vs full acceptance

Device acceptance still pending; synthetic fixtures are generated 16×16 PNG, 32×32 one-second blue H264 MP4, and 1.25-second synthetic muted AAC fixture. The APK runs actual Android codecs but not user selection. The new SDK extension is typed Blood + SDK35 Java; no new diagnostic permissions needed. SDK callers must declare location, RECORD_AUDIO, BLUETOOTH_SCAN (and current OS requirements) only for opted-in APIs, obtain Android runtime grants and explicit foreground consent; no implicit request. No data leaves device. The optional location/mic APIs return private data to the SDK caller and must never be logged. BLE scan outputs bounded count only, no device IDs. The diagnostic doesn't call these sensitive APIs.

| ID | Actual implementation/evidence | Full diagnostic acceptance |
|---|---|---|
|113|existing scoped image picker/metadata + actual bounded PNG decode op109|SKIP full selection, real synthetic codec check possible|
|114|existing scoped video picker/metadata/thumb + actual scaled MP4 frame decode op110|SKIP full selection|
|115|existing audio picker/metadata + actual muted local audio timeline playback op111|SKIP full selection/audible playback|
|116|existing camera preview only|NOT_IMPLEMENTED full resolution|
|117|existing camera preview thumbnail only|NOT_IMPLEMENTED live lens/orientation|
|118|op120 explicit consent and granted mic, 250ms 8kHz mono PCM16 in memory, bounded nonblocking read/cleanup|SKIP device consent|
|119|audio synthetic playback start and stop/release; no audio focus/pause/seek acceptance|NOT_IMPLEMENTED complete controls|
|120|location and microphone grant rechecked, cancellation on pause, no revocation-in-operation test|NOT_IMPLEMENTED full revocation lifecycle|
|121|no transcode/export|NOT_IMPLEMENTED|
|122|no synchronized sustained capture|NOT_IMPLEMENTED|
|123|op119 one current coarse network-provider fix, explicit consent+permission, quantized coordinates, callback timeout|SKIP consent/device|
|124|op119 fine GPS provider, checks grant on callback, cancels on pause|SKIP consent/revocation|
|125|op112 disabled location state, never tracks|PASS only if actual device disabled; otherwise SKIP|
|126|op113 permission/capability state; no discovery|PASS actual capability result only|
|127|op121 explicit consent, granted scan, bounded 2s actual BLE callback count only; no IDs|SKIP test accessory|
|128|no device connection/read-write/disconnect|NOT_IMPLEMENTED|
|129|op114 NFC capability/permission state only|SKIP actual dummy tag read|
|130|no NFC write|NOT_IMPLEMENTED|
|131|op115 bounded accelerometer samples, finite values, unregister and quiet check|PASS if actual count=3, zero late callbacks|
|132|pause cancels/unregisters active observer; physical lifecycle not exercised in one-click|SKIP actual pause/revocation|
|133|op116 real battery broadcast and thermal listener, bounded observation, cleanup|PASS only both callbacks and removed|
|134|op117 typed OS/ABI hardware capabilities, current phone only|SKIP multi-device matrix|

Reusable host integration: MediaDeviceService dispatch handles 109–121; route op118 auxiliary cancel targeting primary, with Activity lifecycle calls already wired. New AdvancedMediaService results use typed `decode_advanced`. Keep diagnostic labels honest; no physical device or actual OS callback execution claimed by this cloud build. MediaLane is one-click synthetic safe sequence; forward lifecycle methods. It directly uses reusable adapter rather than native Blood binding. Media source incorporates camera callback deadline/fence generation patch from core agent.
