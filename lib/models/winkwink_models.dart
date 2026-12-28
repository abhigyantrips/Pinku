import 'dart:ui';

enum NfcMode {
  idle,
  armedInspect,
  transferring,
  success,
  error;

  static NfcMode fromWire(String? value) {
    return switch (value) {
      'ARMED_INSPECT' => NfcMode.armedInspect,
      'TRANSFERRING' => NfcMode.transferring,
      'SUCCESS' => NfcMode.success,
      'ERROR' => NfcMode.error,
      _ => NfcMode.idle,
    };
  }
}

class PaletteInfo {
  const PaletteInfo({
    required this.name,
    required this.colors,
  });

  final String name;
  final List<Color> colors;

  factory PaletteInfo.fromMap(Map<Object?, Object?> map) {
    final rawColors = (map['colors'] as List<Object?>?) ?? const [];
    return PaletteInfo(
      name: (map['name'] as String?) ?? '',
      colors: rawColors
          .whereType<num>()
          .map((c) => Color(c.toInt() & 0xFFFFFFFF))
          .toList(growable: false),
    );
  }
}

class PanelInfo {
  const PanelInfo({
    required this.id,
    required this.displayName,
    required this.width,
    required this.height,
    required this.colorModel,
    required this.palettes,
  });

  final String id;
  final String displayName;
  final int width;
  final int height;
  final String colorModel;
  final List<PaletteInfo> palettes;

  factory PanelInfo.fromMap(Map<Object?, Object?> map) {
    final rawPalettes = (map['palettes'] as List<Object?>?) ?? const [];
    return PanelInfo(
      id: (map['id'] as String?) ?? 'E0154A66',
      displayName: (map['displayName'] as String?) ?? 'Unknown',
      width: (map['width'] as num?)?.toInt() ?? 200,
      height: (map['height'] as num?)?.toInt() ?? 200,
      colorModel: (map['colorModel'] as String?) ?? '',
      palettes: rawPalettes
          .whereType<Map<Object?, Object?>>()
          .map(PaletteInfo.fromMap)
          .toList(growable: false),
    );
  }
}

class LabeledOption {
  const LabeledOption({
    required this.id,
    required this.label,
  });

  final String id;
  final String label;

  factory LabeledOption.fromMap(Map<Object?, Object?> map) {
    return LabeledOption(
      id: (map['id'] as String?) ?? '',
      label: (map['label'] as String?) ?? '',
    );
  }
}

class ImageOptions {
  const ImageOptions({
    this.algorithm = 'FLOYD_STEINBERG',
    this.fitMode = 'CROP_FILL',
    this.rotationDegrees = 0,
    this.brightness = 0,
    this.contrast = 1.0,
    this.saturation = 1.0,
    this.ditherStrength = 0.85,
    this.paletteIndex = 0,
  });

  final String algorithm;
  final String fitMode;
  final int rotationDegrees;
  final int brightness;
  final double contrast;
  final double saturation;
  final double ditherStrength;
  final int paletteIndex;

  ImageOptions copyWith({
    String? algorithm,
    String? fitMode,
    int? rotationDegrees,
    int? brightness,
    double? contrast,
    double? saturation,
    double? ditherStrength,
    int? paletteIndex,
  }) {
    return ImageOptions(
      algorithm: algorithm ?? this.algorithm,
      fitMode: fitMode ?? this.fitMode,
      rotationDegrees: rotationDegrees ?? this.rotationDegrees,
      brightness: brightness ?? this.brightness,
      contrast: contrast ?? this.contrast,
      saturation: saturation ?? this.saturation,
      ditherStrength: ditherStrength ?? this.ditherStrength,
      paletteIndex: paletteIndex ?? this.paletteIndex,
    );
  }

  factory ImageOptions.fromMap(Map<Object?, Object?> map) {
    return ImageOptions(
      algorithm: (map['algorithm'] as String?) ?? 'FLOYD_STEINBERG',
      fitMode: (map['fitMode'] as String?) ?? 'CROP_FILL',
      rotationDegrees: (map['rotationDegrees'] as num?)?.toInt() ?? 0,
      brightness: (map['brightness'] as num?)?.toInt() ?? 0,
      contrast: (map['contrast'] as num?)?.toDouble() ?? 1.0,
      saturation: (map['saturation'] as num?)?.toDouble() ?? 1.0,
      ditherStrength: (map['ditherStrength'] as num?)?.toDouble() ?? 0.85,
      paletteIndex: (map['paletteIndex'] as num?)?.toInt() ?? 0,
    );
  }
}

class TagDiagnosticsInfo {
  const TagDiagnosticsInfo({
    required this.uidHex,
    required this.deviceName,
    required this.apiVersion,
    required this.compressionSupported,
    required this.compressionWindowSize,
    required this.eepromSizeBytes,
    required this.authRequired,
    required this.signalMeasureSupported,
    required this.snAscii,
    required this.snHead,
    required this.detectedPanelId,
    required this.detectedPanelName,
    required this.hasKnownAuthCode,
  });

  final String uidHex;
  final String deviceName;
  final String apiVersion;
  final bool compressionSupported;
  final int compressionWindowSize;
  final int eepromSizeBytes;
  final bool authRequired;
  final bool signalMeasureSupported;
  final String snAscii;
  final String? snHead;
  final String? detectedPanelId;
  final String? detectedPanelName;
  final bool hasKnownAuthCode;

  factory TagDiagnosticsInfo.fromMap(Map<Object?, Object?> map) {
    return TagDiagnosticsInfo(
      uidHex: (map['uidHex'] as String?) ?? '',
      deviceName: (map['deviceName'] as String?) ?? '',
      apiVersion: (map['apiVersion'] as String?) ?? '',
      compressionSupported: (map['compressionSupported'] as bool?) ?? false,
      compressionWindowSize:
          (map['compressionWindowSize'] as num?)?.toInt() ?? 0,
      eepromSizeBytes: (map['eepromSizeBytes'] as num?)?.toInt() ?? 0,
      authRequired: (map['authRequired'] as bool?) ?? false,
      signalMeasureSupported: (map['signalMeasureSupported'] as bool?) ?? false,
      snAscii: (map['snAscii'] as String?) ?? '',
      snHead: map['snHead'] as String?,
      detectedPanelId: map['detectedPanelId'] as String?,
      detectedPanelName: map['detectedPanelName'] as String?,
      hasKnownAuthCode: (map['hasKnownAuthCode'] as bool?) ?? false,
    );
  }
}

class WinkWinkState {
  const WinkWinkState({
    this.nfcSupported = true,
    this.nfcEnabled = true,
    this.hasImage = false,
    this.sourceWidth = 0,
    this.sourceHeight = 0,
    this.selectedPanelId = 'E0154A66',
    this.options = const ImageOptions(),
    this.nfcMode = NfcMode.idle,
    this.statusMessage = 'Pick an image or inspect your keychain',
    this.progressPercent = 0,
    this.signalPercent = 0,
    this.lastDiagnostics,
    this.customPasswordHex = '',
    this.skipSignalWait = false,
    this.logs = const [],
  });

  final bool nfcSupported;
  final bool nfcEnabled;
  final bool hasImage;
  final int sourceWidth;
  final int sourceHeight;
  final String selectedPanelId;
  final ImageOptions options;
  final NfcMode nfcMode;
  final String statusMessage;
  final int progressPercent;
  final int signalPercent;
  final TagDiagnosticsInfo? lastDiagnostics;
  final String customPasswordHex;
  final bool skipSignalWait;
  final List<String> logs;

  WinkWinkState copyWith({
    bool? nfcSupported,
    bool? nfcEnabled,
    bool? hasImage,
    int? sourceWidth,
    int? sourceHeight,
    String? selectedPanelId,
    ImageOptions? options,
    NfcMode? nfcMode,
    String? statusMessage,
    int? progressPercent,
    int? signalPercent,
    TagDiagnosticsInfo? lastDiagnostics,
    String? customPasswordHex,
    bool? skipSignalWait,
    List<String>? logs,
  }) {
    return WinkWinkState(
      nfcSupported: nfcSupported ?? this.nfcSupported,
      nfcEnabled: nfcEnabled ?? this.nfcEnabled,
      hasImage: hasImage ?? this.hasImage,
      sourceWidth: sourceWidth ?? this.sourceWidth,
      sourceHeight: sourceHeight ?? this.sourceHeight,
      selectedPanelId: selectedPanelId ?? this.selectedPanelId,
      options: options ?? this.options,
      nfcMode: nfcMode ?? this.nfcMode,
      statusMessage: statusMessage ?? this.statusMessage,
      progressPercent: progressPercent ?? this.progressPercent,
      signalPercent: signalPercent ?? this.signalPercent,
      lastDiagnostics: lastDiagnostics ?? this.lastDiagnostics,
      customPasswordHex: customPasswordHex ?? this.customPasswordHex,
      skipSignalWait: skipSignalWait ?? this.skipSignalWait,
      logs: logs ?? this.logs,
    );
  }

  factory WinkWinkState.fromMap(Map<Object?, Object?> map) {
    final optionsMap = map['options'] as Map<Object?, Object?>?;
    final diagMap = map['lastDiagnostics'] as Map<Object?, Object?>?;
    final rawLogs = (map['logs'] as List<Object?>?) ?? const [];
    return WinkWinkState(
      nfcSupported: (map['nfcSupported'] as bool?) ?? true,
      nfcEnabled: (map['nfcEnabled'] as bool?) ?? true,
      hasImage: (map['hasImage'] as bool?) ?? false,
      sourceWidth: (map['sourceWidth'] as num?)?.toInt() ?? 0,
      sourceHeight: (map['sourceHeight'] as num?)?.toInt() ?? 0,
      selectedPanelId: (map['selectedPanelId'] as String?) ?? 'E0154A66',
      options: optionsMap != null
          ? ImageOptions.fromMap(optionsMap)
          : const ImageOptions(),
      nfcMode: NfcMode.fromWire(map['nfcMode'] as String?),
      statusMessage: (map['statusMessage'] as String?) ??
          'Pick an image or inspect your keychain',
      progressPercent: (map['progressPercent'] as num?)?.toInt() ?? 0,
      signalPercent: (map['signalPercent'] as num?)?.toInt() ?? 0,
      lastDiagnostics:
          diagMap != null ? TagDiagnosticsInfo.fromMap(diagMap) : null,
      customPasswordHex: (map['customPasswordHex'] as String?) ?? '',
      skipSignalWait: (map['skipSignalWait'] as bool?) ?? false,
      logs: rawLogs.whereType<String>().toList(growable: false),
    );
  }
}

class DefaultCatalog {
  static const List<PanelInfo> panels = [
    PanelInfo(
      id: 'E0154A66',
      displayName: '1.54" 4-Color (E0154A66)',
      width: 200,
      height: 200,
      colorModel: '4-Color (Black / White / Yellow / Red)',
      palettes: [
        PaletteInfo(
          name: '4-Color (B/W/Y/R)',
          colors: [
            Color(0xFF000000),
            Color(0xFFFFFFFF),
            Color(0xFFFFFF00),
            Color(0xFFFF0000),
          ],
        ),
        PaletteInfo(
          name: '3-Color on 4C (B/W/R)',
          colors: [
            Color(0xFF000000),
            Color(0xFFFFFFFF),
            Color(0xFFFF0000),
          ],
        ),
      ],
    ),
    PanelInfo(
      id: 'HE0154203Y',
      displayName: '1.54" 3-Color L (HE0154203Y)',
      width: 152,
      height: 152,
      colorModel: '3-Color (Black / White / Red)',
      palettes: [
        PaletteInfo(
          name: '3-Color (B/W/R)',
          colors: [Color(0xFF000000), Color(0xFFFFFFFF), Color(0xFFFF0000)],
        ),
        PaletteInfo(
          name: 'Black & White',
          colors: [Color(0xFF000000), Color(0xFFFFFFFF)],
        ),
      ],
    ),
    PanelInfo(
      id: 'HINKE0154A07A1',
      displayName: '1.54" 3-Color H (HINK-E0154A07)',
      width: 200,
      height: 200,
      colorModel: '3-Color (Black / White / Red)',
      palettes: [
        PaletteInfo(
          name: '3-Color (B/W/R)',
          colors: [Color(0xFF000000), Color(0xFFFFFFFF), Color(0xFFFF0000)],
        ),
        PaletteInfo(
          name: 'Black & White',
          colors: [Color(0xFF000000), Color(0xFFFFFFFF)],
        ),
      ],
    ),
    PanelInfo(
      id: 'E0154A206',
      displayName: '1.54" Black & White F (E0154A206)',
      width: 200,
      height: 200,
      colorModel: '2-Color (Black / White)',
      palettes: [
        PaletteInfo(
          name: 'Black & White',
          colors: [Color(0xFF000000), Color(0xFFFFFFFF)],
        ),
      ],
    ),
    PanelInfo(
      id: 'T0154A01_A0',
      displayName: '1.54" 6-Color Spectra 6 (T0154A01)',
      width: 240,
      height: 240,
      colorModel: '6-Color (Spectra 6)',
      palettes: [
        PaletteInfo(
          name: 'Spectra 6 (Default)',
          colors: [
            Color(0xFF000000),
            Color(0xFFFFFFFF),
            Color(0xFFFFFF00),
            Color(0xFFFF0000),
            Color(0xFF0000FF),
            Color(0xFF00FF00),
          ],
        ),
        PaletteInfo(
          name: 'Spectra 6 (Photo)',
          colors: [
            Color(0xFF000000),
            Color(0xFFFFFFFF),
            Color(0xFFFFEC13),
            Color(0xFF830000),
            Color(0xFF0246DC),
            Color(0xFF1F4E1E),
          ],
        ),
      ],
    ),
  ];

  static const List<LabeledOption> algorithms = [
    LabeledOption(id: 'FLOYD_STEINBERG', label: 'Floyd-Steinberg'),
    LabeledOption(id: 'ATKINSON', label: 'Atkinson (Crisp)'),
    LabeledOption(id: 'STUCKI', label: 'Stucki (Smooth)'),
    LabeledOption(id: 'JARVIS', label: 'Jarvis-Judice-Ninke'),
    LabeledOption(id: 'BAYER_4X4', label: 'Ordered (Bayer 4×4)'),
    LabeledOption(id: 'NEAREST', label: 'Threshold (No Dither)'),
  ];

  static const List<LabeledOption> fitModes = [
    LabeledOption(id: 'CROP_FILL', label: 'Fill (Crop)'),
    LabeledOption(id: 'FIT_PAD', label: 'Fit (White Pad)'),
  ];
}
