# TNEPD / LaiTuShow NFC E-Ink Keychain Protocol

Reverse-engineered from `com.chivotech.laitushow` (v2.1.4) for clean-room FOSS interoperability in **WinkWink**.

## Why Rebuild?

The stock `com.chivotech.laitushow` APK requests **15+ permissions**, bundles Umeng telemetry (`libumeng-spy.so`, `libumonitor.so`, `libucrash.so`), queries Chinese app stores, fetches an AES-encrypted auth table from Alibaba Cloud OSS on startup, and asks for:
- `CAMERA`, `READ_EXTERNAL_STORAGE`, `WRITE_EXTERNAL_STORAGE`
- `BLUETOOTH`, `BLUETOOTH_ADMIN`, `BLUETOOTH_CONNECT`, `BLUETOOTH_SCAN`
- `ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION`
- `INTERNET`, `ACCESS_NETWORK_STATE`, `AD_ID`, `CHECK_LICENSE`, `freemme.permission.msa`

The actual hardware keychain only uses **NFC-A (ISO 14443-3A)**. WinkWink requires **only `android.permission.NFC`** and zero vendor `.so` binaries.

---

## 1. Transport & Framing (`NfcA`)

- Tech: `android.nfc.tech.NfcA`, timeout `50 ms`.
- Pacing: sleep `10 ms` after each transceive; every 50 packets sleep `100 ms`.
- Retries: up to 3 attempts on `TagLostException` (sleep `500 ms` and reconnect).
- Max payload per frame: **120 bytes** (plus 2-byte header = 122 bytes total).

### Frame Header (`0x5A`)
All protocol commands (except raw memory page reads) are wrapped in a 2-byte header:

```
TX: [0x5A] [(seq << 4) | (sync << 2)] [payload...]
RX: [0x5A] [(seq << 4) | (status << 2)] [response...]
```

- Each logical phase starts a fresh session with `seq = 0, sync = 1` (`0x5A 0x04`).
- Subsequent packets increment `seq = (seq + 1) & 0x0F` with `sync = 0`.
- RX `status`: `0` = OK, `1` = out of sync, `2` = packet loss.
- RX body `[0xFD, 0xFD]` indicates password verification failure.

---

## 2. Session Flow

### Step 1: Read Firmware Info (`0xBC 0xB1`)
- Send framed `[0xBC, 0xB1]`.
- Response (>= 35 bytes):
  - `[0..29]`: Null-terminated UTF-8 device name
  - `[30..32]`: API version `major.minor.patch`
  - `[33]`: Auth flag (`!= 0`)
  - `[34]`: BLE flag (`!= 0`)
  - `[35]` (`minor >= 2`): Compression flag. Non-zero enables FastLZ Level 1 with sliding-window max distance `1 << (((flag >> 4) & 0x0F) + 8)` bytes.
  - `[36]` (`minor >= 2`): Signal measurement mode (`0` = none, `1` = v1 `0xBD 0x51`, `>= 2` = v2 `0xBD 0x57`).
  - `[37]` (`minor in 5..7`): EEPROM flag. If `(flag & 0xF0) != 0`, EEPROM size is `(1 << (flag & 0x0F)) * 1024` bytes.
  - Remaining bytes carry hardware capacitor/voltage specs (`vMin`, `vMax`, `cap_uF`, `r1`, `eff`, `r2`).

### Step 2: Read Product SN (Raw NFC-A Memory Read)
- Unframed ISO 14443-3A `READ` (`0x30`):
  - Pages 24 & 28 (`[0x30, 0x18, 0x00]` and `[0x30, 0x1C, 0x00]`) for 1.54" keychains or API >= `1.6.5` (pages 32 & 36 on older non-keychain boards).
- Printable ASCII bytes from page 24 + first 3 bytes of page 28 form `snAscii`, e.g. `11DP11q...`:
  - `snAscii[0..1]` + `snAscii[2..3] == "DP"` identifies the keychain panel:
    - `00` → `HE0154203Y` (152×152, 3-color BWR, Mirror Y)
    - `10` → `HINK-E0154A07-A1` (200×200, 3-color BWR)
    - `11` → `E0154A66` (200×200, 4-color BWRY)
    - `12` → `E0154A206` (200×200, 2-color BW, Mirror Y)
    - `23` → `T0154A01_A0` (240×240, 6-color Spectra 6)
  - `snAscii[2..6]` (5 chars, e.g. `DP00q`, `DP01q`, `DP11q`) selects the 15-byte handshake password from the bundled lookup table (default: 15 zero bytes).

### Step 3: NFC Signal / Power Check (Optional, `0xBD 0x57` / `0xBD 0x51`)
- Polls capacitor & rectifier telemetry (`Vmax`, `Vload`, `Rrx`, `Vcap`) and simulates refresh energy against the panel's current-draw profile until signal > 39% for 10 samples.

### Step 4: Handshake Password (`0xFD`)
- Send framed `[0xFD, <15 bytes>]`. Expect `[0xFD, 0x01]`.

### Step 5: EPD Script & Image Transfer (`0xCD` / `0xCC`)
- Wake/ready check: `[0xCD, 0x01]` → expect `[0x00, 0x00]`.
- Hardware reset pulse: `[0xCD, 0x01]`, sleep `ms`, `[0xCD, 0x02]`.
- SPI command passthrough: `[0xCD, 0x03, len, <spi_cmd>, <spi_args...>]` → expect `[0x00, 0x00]`.
- Image streaming:
  - Uncompressed chunks: `[0xCD, 0x04, chunkLen, ...bytes]` (max 117 bytes/packet), terminated by `[0xCD, 0x04, 0x00]`.
  - FastLZ1 compressed chunks: `[0xCD, 0x05, chunkLen, ...bytes]`, terminated by `[0xCD, 0x05, 0x00]`. Response `[0x00, 0x00]` = ACK; `[0x00, 0x01]` = busy (sleep 20 ms and resend same chunk).
  - Bit-remapping (6-color Spectra 6 on API >= 1.6.1): `[0xCD, 0x86, rawBits, txBits, <u16le map entries...>]`.
- Busy pin polling: `[0xCD, 0x08]` every 50 ms until `[0x11, 0x11]` (active-high busy) or `[0x22, 0x22]` (active-low busy).

### Image Encoding & FastLZ1 Compression
- **2-section panels** (`HE0154203Y`, `HINK-E0154A07-A1`): Two 1-bpp planes (Black/White via `0x24`, Red via `0x26`), bitwise-inverted (`~byte`), MSB-first.
- **Unified panels** (`E0154A66`, `E0154A206`, `T0154A01_A0`): Packed MSB-first (`E0154A66` = 2 bpp: Black=`0`, White=`1`, Yellow=`2`, Red=`3`; `E0154A206` = 1 bpp; `T0154A01_A0` = 4 bpp or 3 bpp remapped).
- **Compression**: Standard FastLZ Level 1 with a board-specific sliding-window cap (`distance < maxDistance` where `maxDistance = boardFirmwareInfo.compressionWindowSize`, typically 1024–8192 bytes).
