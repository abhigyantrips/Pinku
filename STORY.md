# The Story Behind WinkWink

## Why This App Exists

It started with a neat little piece of company swag: a passive, battery-free **1.54" NFC e-ink keychain**. Tap it to the back of an Android phone, wait a few seconds while it harvests power from the NFC field, and the e-paper screen updates to hold a crisp new image indefinitely with zero battery.

The catch was the companion app required to flash images to it: **LaiTuShow** (`com.chivotech.laitushow`, v2.1.4).

Before you could even put a picture on a tiny passive NFC tag, LaiTuShow requested an absurd list of permissions and bundled heavy third-party tracking:

- `CAMERA`, `READ_EXTERNAL_STORAGE`, `WRITE_EXTERNAL_STORAGE`
- `BLUETOOTH`, `BLUETOOTH_ADMIN`, `BLUETOOTH_CONNECT`, `BLUETOOTH_SCAN`
- `ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION`
- `INTERNET`, `ACCESS_NETWORK_STATE`, `AD_ID`, `CHECK_LICENSE`, `freemme.permission.msa`
- Native tracking/telemetry SDKs: `libumeng-spy.so`, `libumonitor.so`, `libucrash.so`, `libucrash-core.so`
- Queries for Chinese app markets (`huawei`, `honor`, `xiaomi`, `oppo`, `vivo`, `qqdownloader`)
- An Alibaba Cloud OSS call on startup (`oss-cn-hangzhou.aliyuncs.com/authCodeALL.txt`) just to download a tiny lookup table

None of that is needed to talk to an NFC e-ink keychain. Flashing an image to this hardware requires **only NFC**—no internet, no location, no Bluetooth, no camera, no broad storage access, and no opaque tracking binaries.

**WinkWink** is a clean-room, open-source replacement built so you can read every line of code, verify that it asks for **only `android.permission.NFC`**, and keep flashing your keychain offline forever—even if the vendor's servers disappear.

---

## Reverse-Engineering LaiTuShow

The original split APKs (`base.apk`, `split_config.arm64_v8a.apk`, `split_config.en.apk`, `split_config.xxhdpi.apk`) were pulled directly from an Android phone via `adb` (stored locally in `reference-apk/`, excluded from git via `.gitignore`).

### 1. Inspecting the APK Structure
Unpacking `base.apk` and `split_config.arm64_v8a.apk` revealed a hybrid architecture:
- A Flutter UI layer (`libflutter.so`, `libapp.so`), which turned out to be purely UI chrome.
- A native Android MethodChannel bridge (`com.chivotech.laitushow.TNEPDPlugin`) calling into an embedded Java/Kotlin hardware driver SDK under `com.tnepd.*` and short-named packages `a`–`l`.
- One hardware-relevant native library: `libnative-imlib.so`, alongside Zomato's `libNativeImageProcessor.so` and the Umeng telemetry blobs.

### 2. Decompiling the Java/Kotlin Driver (`jadx`)
Decompiling `base.apk` with `jadx` showed that the TNEPD driver SDK was only lightly obfuscated, exposing the entire protocol clearly:

- **Transport (`h.c`, `h.d`, `e.a`, `e.b`)**:
  - Uses standard Android `NfcA` (ISO 14443-3A) with a `50 ms` timeout, `10 ms` inter-packet delay (`100 ms` pause every 50 packets to avoid starving the keychain's harvested power capacitor), and a `120`-byte maximum payload per frame.
  - Frames every command in a 2-byte header: `[0x5A, (seq << 4) | (sync << 2)]`, where each phase resets `seq = 0, sync = 1` (`0x5A 0x04`) and then rolls `seq` modulo 16 with `sync = 0`.
- **Firmware Discovery (`d.h`, `c.a`)**:
  - Sends framed `0xBC 0xB1` and receives a 35–49 byte struct describing the board name, API version (`major.minor.patch`), auth flag, BLE flag, FastLZ compression flag & sliding-window size, signal-measurement mode, EEPROM flag & size, and capacitor/rectifier hardware constants.
- **Panel Auto-Detection (`d.g`)**:
  - Sends raw unframed ISO 14443-3A `READ` (`0x30`) commands to memory pages `24` and `28` (`0x30 0x18 0x00` and `0x30 0x1C 0x00`).
  - Extracts printable ASCII characters to form the product serial string (e.g., `11DP11q...`):
    - Bytes `0..1` + family `DP` map to the exact 1.54" display (`00` → `HE0154203Y` 3-color L, `10` → `HINK-E0154A07-A1` 3-color H, `11` → `E0154A66` 4-color BWRY, `12` → `E0154A206` 2-color fast, `23` → `T0154A01_A0` 6-color Spectra 6).
    - Bytes `2..6` (`DP00q`, `DP01q`, `DP11q`, etc.) index a small batch-handshake table.
- **Offline Batch Table (`com.tnepd.utils.a`, `com.tnepd.utils.f`, `assets/CodeAll.txt`)**:
  - On startup, LaiTuShow tried to download `authCodeALL.txt` from Alibaba Cloud OSS, falling back to the bundled `assets/CodeAll.txt` encrypted with a hardcoded AES-256-CBC key.
  - Inspecting the bundled asset revealed an 11-entry JSON lookup table mapping 5-character batch prefixes to 15-byte hex handshake sequences sent via `0xFD <15 bytes>` (most of which are simply 15 zero bytes). Including this table statically—plus an optional custom hex field in settings—eliminates all network dependencies.
- **Power/Signal Telemetry (`d.e`, `i.a`, `PowerProfiles`)**:
  - Polls `0xBD 0x57` (or legacy `0xBD 0x51`) to read rectifier `Vmax`, `Vload`, `Rrx`, and capacitor voltage `Vcap`, then runs a discrete-time capacitor discharge simulation against each panel's 3,000-sample current-draw profile to verify the phone is aligned tightly enough with the keychain's NFC coil before refreshing.
- **EPD Driver Scripts (`d.d`, `c.c`, `EPDs`, `EPDDriverScripts`)**:
  - Each e-paper panel has an init sequence, image transfer block(s), and refresh/deep-sleep sequence sent through generic SPI passthrough (`0xCD 0x03`), reset pulses (`0xCD 0x01` / `0xCD 0x02`), image data packets (`0xCD 0x04` uncompressed or `0xCD 0x05` compressed, plus optional `0xCD 0x86` bit-remapping for Spectra 6), and busy-pin polling (`0xCD 0x08` expecting `0x11 0x11` or `0x22 0x22`).
  - Boards with sufficient onboard EEPROM can alternatively run an EEPROM script mode (`0xCC 0x02` CRC check, `0xCD 0x14`/`0xCD 0x15` chunked EEPROM writes, `0xCC 0x01` trigger).

### 3. Disassembling `libnative-imlib.so` (`llvm-objdump`)
Exported symbols showed `libnative-imlib.so` was used for two things:
1. Error-diffusion dithering (`Java_chivotech_tnepd_IMLib_erw`), which we replaced with a clean pure-Kotlin multi-algorithm dithering engine.
2. FastLZ Level 1 compression (`Java_chivotech_tnepd_IMLib_FcompressL1`).

Disassembling `Java_chivotech_tnepd_IMLib_FcompressL1` and `fastlz1_compress` with `llvm-objdump` caught a critical hardware-specific detail: unlike upstream FastLZ (which hardcodes `MAX_L1_DISTANCE = 8192`), LaiTuShow's `fastlz1_compress` takes an extra `max_distance` argument (`boardFirmwareInfo.compressionWindowSize`, computed as `1 << (((compressFlag >> 4) & 0x0F) + 8)`). Because the keychain's tiny MCU has limited SRAM for its decompression ring buffer, any back-reference at or beyond `max_distance` must be rejected by the compressor. Re-implementing FastLZ Level 1 in pure Kotlin with that exact sliding-window cap allowed the keychain to decompress and render images on the very first tap.

---

## Building WinkWink

With the protocol understood end to end, **WinkWink** was written from scratch in pure Kotlin + Jetpack Compose:
- **Zero telemetry, zero network calls, zero vendor `.so` binaries.**
- **Single Android permission**: `android.permission.NFC` (image selection uses Android's permissionless Photo Picker).
- **Pixel-accurate live preview** with nearest-neighbor scaling, 6 dithering algorithms (Floyd-Steinberg, Atkinson, Stucki, Jarvis-Judice-Ninke, Bayer 4×4, Threshold), brightness/contrast/saturation/dither controls, crop/fit, and rotation.
- **Seamless panel auto-detection** and a built-in **Tag Inspector** + protocol log.
- **Configuration-change resilient**: all image, settings, and NFC transfer state lives in `WinkWinkViewModel` (and preferences persist across launches), so auto-rotating the phone never drops your loaded image or adjustments.

See [PROTOCOL.md](PROTOCOL.md) for the byte-level specification and [README.md](README.md) for build instructions.
