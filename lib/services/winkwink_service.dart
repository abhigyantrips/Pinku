import 'dart:async';
import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';

import '../models/winkwink_models.dart';

abstract class WinkWinkBridgeClient {
  Future<Map<Object?, Object?>?> getInitialState();
  Stream<dynamic> get events;
  Future<void> pickImage();
  Future<void> selectPanel(String panelId);
  Future<void> updateOptions(Map<String, Object?> patch);
  Future<void> resetAdjustments();
  Future<void> updateCustomPassword(String value);
  Future<void> updateSkipSignalWait(bool skip);
  Future<void> armInspect();
  Future<void> cancelTransfer();
  Future<void> clearLogs();
  Future<void> openNfcSettings();
}

class MethodChannelWinkWinkClient implements WinkWinkBridgeClient {
  static const _methodChannel = MethodChannel('org.winkwink.app/channel');
  static const _eventChannel = EventChannel('org.winkwink.app/events');

  Stream<dynamic>? _events;

  @override
  Stream<dynamic> get events => _events ??= _eventChannel.receiveBroadcastStream();

  @override
  Future<Map<Object?, Object?>?> getInitialState() async {
    final res = await _methodChannel.invokeMethod<dynamic>('getInitialState');
    if (res is Map<Object?, Object?>) return res;
    return null;
  }

  @override
  Future<void> pickImage() => _methodChannel.invokeMethod('pickImage');

  @override
  Future<void> selectPanel(String panelId) =>
      _methodChannel.invokeMethod('selectPanel', {'panelId': panelId});

  @override
  Future<void> updateOptions(Map<String, Object?> patch) =>
      _methodChannel.invokeMethod('updateOptions', patch);

  @override
  Future<void> resetAdjustments() =>
      _methodChannel.invokeMethod('resetAdjustments');

  @override
  Future<void> updateCustomPassword(String value) =>
      _methodChannel.invokeMethod('updateCustomPassword', {'value': value});

  @override
  Future<void> updateSkipSignalWait(bool skip) =>
      _methodChannel.invokeMethod('updateSkipSignalWait', {'skip': skip});

  @override
  Future<void> armInspect() => _methodChannel.invokeMethod('armInspect');

  @override
  Future<void> cancelTransfer() =>
      _methodChannel.invokeMethod('cancelTransfer');

  @override
  Future<void> clearLogs() => _methodChannel.invokeMethod('clearLogs');

  @override
  Future<void> openNfcSettings() =>
      _methodChannel.invokeMethod('openNfcSettings');
}

class WinkWinkController extends ChangeNotifier {
  WinkWinkController({WinkWinkBridgeClient? client})
      : _client = client ?? MethodChannelWinkWinkClient();

  final WinkWinkBridgeClient _client;
  StreamSubscription<dynamic>? _eventSub;

  List<PanelInfo> _panels = DefaultCatalog.panels;
  List<LabeledOption> _algorithms = DefaultCatalog.algorithms;
  List<LabeledOption> _fitModes = DefaultCatalog.fitModes;
  WinkWinkState _state = const WinkWinkState();
  Uint8List? _previewPng;
  bool _initialized = false;

  List<PanelInfo> get panels => _panels;
  List<LabeledOption> get algorithms => _algorithms;
  List<LabeledOption> get fitModes => _fitModes;
  WinkWinkState get state => _state;
  Uint8List? get previewPng => _previewPng;
  bool get initialized => _initialized;

  PanelInfo get selectedPanel {
    for (final panel in _panels) {
      if (panel.id == _state.selectedPanelId) return panel;
    }
    return _panels.first;
  }

  PaletteInfo? get selectedPalette {
    final palettes = selectedPanel.palettes;
    if (palettes.isEmpty) return null;
    final idx = _state.options.paletteIndex.clamp(0, palettes.length - 1);
    return palettes[idx];
  }

  Future<void> init() async {
    if (_initialized) return;
    _initialized = true;
    try {
      final initial = await _client.getInitialState();
      if (initial != null) {
        final rawPanels = initial['panels'] as List<Object?>?;
        if (rawPanels != null && rawPanels.isNotEmpty) {
          _panels = rawPanels
              .whereType<Map<Object?, Object?>>()
              .map(PanelInfo.fromMap)
              .toList(growable: false);
        }
        final rawAlgs = initial['algorithms'] as List<Object?>?;
        if (rawAlgs != null && rawAlgs.isNotEmpty) {
          _algorithms = rawAlgs
              .whereType<Map<Object?, Object?>>()
              .map(LabeledOption.fromMap)
              .toList(growable: false);
        }
        final rawFits = initial['fitModes'] as List<Object?>?;
        if (rawFits != null && rawFits.isNotEmpty) {
          _fitModes = rawFits
              .whereType<Map<Object?, Object?>>()
              .map(LabeledOption.fromMap)
              .toList(growable: false);
        }
        final stateMap = initial['state'] as Map<Object?, Object?>?;
        if (stateMap != null) {
          _state = WinkWinkState.fromMap(stateMap);
        }
        final png = initial['previewPng'];
        if (png is Uint8List) {
          _previewPng = png;
        }
        notifyListeners();
      }
      _eventSub = _client.events.listen(_handleEvent, onError: (_) {});
    } on MissingPluginException {
      // Allows widget tests to render cleanly without native Android platform bindings.
      notifyListeners();
    }
  }

  void _handleEvent(dynamic event) {
    if (event is! Map<Object?, Object?>) return;
    final type = event['type'] as String?;
    if (type == 'state') {
      final stateMap = event['state'] as Map<Object?, Object?>?;
      if (stateMap != null) {
        _state = WinkWinkState.fromMap(stateMap);
        notifyListeners();
      }
    } else if (type == 'preview') {
      final png = event['png'];
      if (png is Uint8List) {
        _previewPng = png;
        notifyListeners();
      }
    }
  }

  Future<void> pickImage() => _safeCall(_client.pickImage);

  Future<void> selectPanel(String panelId) async {
    _state = _state.copyWith(
      selectedPanelId: panelId,
      options: _state.options.copyWith(paletteIndex: 0),
    );
    notifyListeners();
    await _safeCall(() => _client.selectPanel(panelId));
  }

  Future<void> updateOptions({
    String? algorithm,
    String? fitMode,
    int? rotationDegrees,
    int? brightness,
    double? contrast,
    double? saturation,
    double? ditherStrength,
    int? paletteIndex,
  }) async {
    final next = _state.options.copyWith(
      algorithm: algorithm,
      fitMode: fitMode,
      rotationDegrees: rotationDegrees != null
          ? ((rotationDegrees % 360) + 360) % 360
          : null,
      brightness: brightness,
      contrast: contrast,
      saturation: saturation,
      ditherStrength: ditherStrength,
      paletteIndex: paletteIndex,
    );
    _state = _state.copyWith(options: next);
    notifyListeners();

    final patch = <String, Object?>{
      'algorithm': ?algorithm,
      'fitMode': ?fitMode,
      if (rotationDegrees != null) 'rotationDegrees': next.rotationDegrees,
      'brightness': ?brightness,
      'contrast': ?contrast,
      'saturation': ?saturation,
      'ditherStrength': ?ditherStrength,
      'paletteIndex': ?paletteIndex,
    };
    await _safeCall(() => _client.updateOptions(patch));
  }

  Future<void> rotate90() =>
      updateOptions(rotationDegrees: (_state.options.rotationDegrees + 90) % 360);

  Future<void> resetAdjustments() async {
    _state = _state.copyWith(
      options: ImageOptions(paletteIndex: _state.options.paletteIndex),
    );
    notifyListeners();
    await _safeCall(_client.resetAdjustments);
  }

  Future<void> updateCustomPassword(String value) async {
    final filtered = value.replaceAll(RegExp(r'[^0-9a-fA-F]'), '');
    final clamped =
        filtered.length > 30 ? filtered.substring(0, 30) : filtered;
    _state = _state.copyWith(customPasswordHex: clamped);
    notifyListeners();
    await _safeCall(() => _client.updateCustomPassword(clamped));
  }

  Future<void> updateSkipSignalWait(bool skip) async {
    _state = _state.copyWith(skipSignalWait: skip);
    notifyListeners();
    await _safeCall(() => _client.updateSkipSignalWait(skip));
  }

  Future<void> armInspect() => _safeCall(_client.armInspect);

  Future<void> cancelTransfer() => _safeCall(_client.cancelTransfer);

  Future<void> clearLogs() async {
    _state = _state.copyWith(logs: const []);
    notifyListeners();
    await _safeCall(_client.clearLogs);
  }

  Future<void> openNfcSettings() => _safeCall(_client.openNfcSettings);

  Future<void> _safeCall(Future<void> Function() fn) async {
    try {
      await fn();
    } on MissingPluginException {
      // No-op in headless widget tests.
    }
  }

  @override
  void dispose() {
    _eventSub?.cancel();
    super.dispose();
  }
}
