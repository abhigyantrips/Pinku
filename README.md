# WinkWink

A minimal, 100% open-source, offline Android app for flashing images to TNEPD / LaiTuShow NFC e-ink keychains — styled as a classic **Windows 95** utility using [`flutter95`](https://pub.dev/packages/flutter95).

Read [STORY.md](STORY.md) for why WinkWink was created and how the proprietary companion app was reverse-engineered, and [PROTOCOL.md](PROTOCOL.md) for the wire-protocol reference.

## Highlights

- **Single permission**: Only `android.permission.NFC`. Uses Android's built-in Photo Picker via a lightweight native MethodChannel—no storage, camera, Bluetooth, location, or internet permissions in release builds.
- **Classic Windows 95 UI (`flutter95`)**: Window title bar, `File`/`Tools`/`Help` menu bar, sunken pixel-accurate e-ink preview, property-sheet tabs (`Display`, `Adjust`, `Tag Info`, `Log`), segmented Win95 progress bar, retro trackbars, and a custom pixel-art launcher icon.
- **Pure Kotlin NFC Protocol Driver**: Clean-room FastLZ1 compressor, power/capacitor telemetry simulator, and EPD script engine in `android/app/src/main/kotlin/org/winkwink/app/`—zero opaque vendor `.so` blobs, zero telemetry SDKs, zero cloud calls.
- **Supported 1.54" Keychain Displays** (auto-detected on tap):
  - `E0154A66` — 1.54" 4-Color (Black / White / Yellow / Red, 200×200)
  - `HE0154203Y` — 1.54" 3-Color L (Black / White / Red, 152×152)
  - `HINKE0154A07A1` — 1.54" 3-Color H (Black / White / Red, 200×200)
  - `E0154A206` — 1.54" 2-Color Fast (Black / White, 200×200)
  - `T0154A01_A0` — 1.54" 6-Color Spectra 6 (240×240)
- **Built-in Image Processing**: Crop/Fit, 90° rotate, brightness, contrast, saturation, dither strength, and 6 dithering algorithms (Floyd-Steinberg, Atkinson, Stucki, Jarvis-Judice-Ninke, Bayer 4×4, Threshold) with nearest-neighbor preview.
- **Tag Inspector**: Tap your keychain without an image (or press `Inspect`) to inspect its UID, firmware API version, FastLZ window size, EEPROM size, SN string, and detected panel.

## Build & Install

```bash
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk
flutter test
flutter build apk --release
adb install -r build/app/outputs/flutter-apk/app-release.apk
```

To run the Kotlin protocol & FastLZ1 unit tests:

```bash
cd android && ./gradlew :app:testDebugUnitTest
```
