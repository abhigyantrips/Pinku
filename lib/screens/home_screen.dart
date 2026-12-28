import 'package:flutter/widgets.dart';
import 'package:flutter95/flutter95.dart';

import '../models/winkwink_models.dart';
import '../services/winkwink_service.dart';
import '../widgets/win95_dialogs.dart';
import '../widgets/win95_widgets.dart';

class WinkWinkHomeScreen extends StatefulWidget {
  const WinkWinkHomeScreen({
    super.key,
    this.controller,
  });

  final WinkWinkController? controller;

  @override
  State<WinkWinkHomeScreen> createState() => _WinkWinkHomeScreenState();
}

class _WinkWinkHomeScreenState extends State<WinkWinkHomeScreen> {
  late final WinkWinkController _controller;
  late final bool _ownsController;
  int _selectedTab = 0;

  @override
  void initState() {
    super.initState();
    _ownsController = widget.controller == null;
    _controller = widget.controller ?? WinkWinkController();
    _controller.init();
  }

  @override
  void dispose() {
    if (_ownsController) {
      _controller.dispose();
    }
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return ListenableBuilder(
      listenable: _controller,
      builder: (context, _) {
        final st = _controller.state;
        final panel = _controller.selectedPanel;
        final palette = _controller.selectedPalette;
        final isTransferring = st.nfcMode == NfcMode.transferring;

        return Elevation95(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              SafeArea(
                bottom: false,
                child: Padding(
                  padding: const EdgeInsets.fromLTRB(10, 4, 10, 4),
                  child: Container(
                    height: 33,
                    decoration: const BoxDecoration(
                      gradient: LinearGradient(
                        colors: [
                          Flutter95.headerDark,
                          Flutter95.headerLight,
                        ],
                      ),
                    ),
                    child: Row(
                      children: [
                        const SizedBox(width: 8),
                        Expanded(
                          child: Text(
                            'Pinku (NFC E-Ink Flasher)',
                            maxLines: 1,
                            overflow: TextOverflow.ellipsis,
                            style: Flutter95.headerTextStyle
                                .copyWith(fontSize: 13),
                          ),
                        ),
                        const SizedBox(width: 6),
                        Button95(
                          height: 24,
                          padding: const EdgeInsets.symmetric(horizontal: 8),
                          onTap: () => showAdvancedSettingsDialog95(
                            context,
                            _controller,
                          ),
                          child: Center(
                            child: Text(
                              'Tools',
                              style:
                                  Flutter95.textStyle.copyWith(fontSize: 12),
                            ),
                          ),
                        ),
                        const SizedBox(width: 3),
                        Button95(
                          height: 24,
                          padding: const EdgeInsets.symmetric(horizontal: 8),
                          onTap: () => showAboutDialog95(context),
                          child: Center(
                            child: Text(
                              'Help',
                              style:
                                  Flutter95.textStyle.copyWith(fontSize: 12),
                            ),
                          ),
                        ),
                        const SizedBox(width: 4),
                      ],
                    ),
                  ),
                ),
              ),
              Expanded(
                child: SingleChildScrollView(
                  padding: const EdgeInsets.fromLTRB(10, 4, 10, 8),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: [
                      if (!st.nfcSupported)
                        _NfcAlertBanner(
                          message: 'This device does not report NFC hardware.',
                        )
                      else if (!st.nfcEnabled)
                        _NfcAlertBanner(
                          message: 'NFC is turned off on this device.',
                          actionLabel: 'Enable NFC...',
                          onAction: _controller.openNfcSettings,
                        ),
                      if (!st.nfcSupported || !st.nfcEnabled)
                        const SizedBox(height: 8),

                      // E-Ink Keychain Preview + Primary Actions
                      _buildPreviewWorkspace(
                        st: st,
                        panel: panel,
                        palette: palette,
                        isTransferring: isTransferring,
                      ),
                      const SizedBox(height: 8),

                      // NFC Transfer / Status Panel
                      _buildNfcStatusPanel(
                        st: st,
                        isTransferring: isTransferring,
                      ),
                      const SizedBox(height: 10),

                      // Classic Win95 Property-Sheet Tabs
                      Win95TabView(
                        tabs: [
                          'Display',
                          'Adjust',
                          'Tag Info',
                          'Log (${st.logs.length})',
                        ],
                        selectedIndex: _selectedTab,
                        onTabSelected: (idx) =>
                            setState(() => _selectedTab = idx),
                        child: switch (_selectedTab) {
                          0 => _buildDisplayTab(st, panel),
                          1 => _buildAdjustTab(st),
                          2 => _buildTagInfoTab(st),
                          _ => _buildLogTab(st),
                        },
                      ),
                    ],
                  ),
                ),
              ),
              Win95StatusBar(
                leftText: _statusBarModeText(st),
                middleText: st.nfcMode == NfcMode.transferring &&
                        st.signalPercent > 0
                    ? 'Sig ${st.signalPercent}%'
                    : null,
                rightText: '${panel.id} • ${panel.width}×${panel.height}',
              ),
            ],
          ),
        );
      },
    );
  }

  Widget _buildPreviewWorkspace({
    required WinkWinkState st,
    required PanelInfo panel,
    required PaletteInfo? palette,
    required bool isTransferring,
  }) {
    final previewBytes = _controller.previewPng;

    return Win95GroupBox(
      title: 'Keychain E-Ink Preview (${panel.width}×${panel.height})',
      padding: const EdgeInsets.fromLTRB(10, 14, 10, 10),
      child: Column(
        children: [
          Center(
            child: Elevation95(
              type: Elevation95Type.down,
              child: Container(
                width: 212,
                height: 212,
                color: Flutter95.white,
                padding: const EdgeInsets.all(2),
                child: previewBytes != null
                    ? Image.memory(
                        previewBytes,
                        fit: BoxFit.fill,
                        filterQuality: FilterQuality.none,
                        gaplessPlayback: true,
                      )
                    : Container(
                        color: const Color(0xFFF6F5EE),
                        alignment: Alignment.center,
                        child: Column(
                          mainAxisSize: MainAxisSize.min,
                          children: [
                            const Win95PixelIcon(
                              kind: Win95IconKind.paint,
                              size: 48,
                            ),
                            const SizedBox(height: 8),
                            Text(
                              'No image selected',
                              style: Flutter95.textStyle.copyWith(
                                fontWeight: FontWeight.bold,
                                fontSize: 13,
                              ),
                            ),
                            const SizedBox(height: 2),
                            Text(
                              '${panel.width} × ${panel.height} px',
                              style: Flutter95.textStyle.copyWith(
                                fontSize: 11,
                                color: Flutter95.grays[3],
                              ),
                            ),
                          ],
                        ),
                      ),
              ),
            ),
          ),
          if (palette != null && palette.colors.isNotEmpty) ...[
            const SizedBox(height: 8),
            Row(
              mainAxisAlignment: MainAxisAlignment.center,
              children: [
                Text(
                  'Ink Palette: ',
                  style: Flutter95.textStyle.copyWith(fontSize: 11),
                ),
                for (final c in palette.colors)
                  Container(
                    width: 14,
                    height: 14,
                    margin: const EdgeInsets.only(right: 4),
                    decoration: BoxDecoration(
                      color: c,
                      border: Border.all(color: Flutter95.black, width: 1),
                    ),
                  ),
              ],
            ),
          ],
          const SizedBox(height: 10),
          Row(
            children: [
              Expanded(
                flex: 3,
                child: Button95(
                  height: 32,
                  padding: const EdgeInsets.symmetric(horizontal: 8),
                  onTap: isTransferring ? null : _controller.pickImage,
                  child: Center(
                    child: Text(
                      st.hasImage ? 'Change Image...' : 'Pick Image...',
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                    ),
                  ),
                ),
              ),
              const SizedBox(width: 6),
              Expanded(
                flex: 2,
                child: Button95(
                  height: 32,
                  padding: const EdgeInsets.symmetric(horizontal: 6),
                  onTap: (st.hasImage && !isTransferring)
                      ? _controller.rotate90
                      : null,
                  child: const Center(
                    child: Text('Rotate 90°', maxLines: 1),
                  ),
                ),
              ),
              const SizedBox(width: 6),
              Expanded(
                flex: 2,
                child: Button95(
                  height: 32,
                  padding: const EdgeInsets.symmetric(horizontal: 6),
                  onTap: isTransferring ? null : _controller.armInspect,
                  child: const Center(
                    child: Text('Inspect', maxLines: 1),
                  ),
                ),
              ),
            ],
          ),
        ],
      ),
    );
  }

  Widget _buildNfcStatusPanel({
    required WinkWinkState st,
    required bool isTransferring,
  }) {
    final (iconKind, headline, accentBg) = switch (st.nfcMode) {
      NfcMode.idle => (
          Win95IconKind.nfc,
          st.hasImage ? 'Ready — tap keychain to phone to flash' : 'Ready',
          Flutter95.background,
        ),
      NfcMode.armedInspect => (
          Win95IconKind.nfc,
          'Hold keychain to phone to inspect…',
          Flutter95.tooltipBackground,
        ),
      NfcMode.transferring => (
          Win95IconKind.nfc,
          'Flashing… ${st.progressPercent}%',
          Flutter95.tooltipBackground,
        ),
      NfcMode.success => (
          Win95IconKind.ok,
          'Complete',
          const Color(0xFFE2F5E2),
        ),
      NfcMode.error => (
          Win95IconKind.error,
          'Transfer Error',
          const Color(0xFFFFE5E5),
        ),
    };

    return Elevation95(
      type: Elevation95Type.down,
      child: Container(
        color: accentBg,
        padding: const EdgeInsets.all(8),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Row(
              crossAxisAlignment: CrossAxisAlignment.center,
              children: [
                Win95PixelIcon(kind: iconKind, size: 24),
                const SizedBox(width: 8),
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(
                        headline,
                        style: Flutter95.textStyle.copyWith(
                          fontWeight: FontWeight.bold,
                          fontSize: 13,
                        ),
                      ),
                      const SizedBox(height: 2),
                      Text(
                        st.statusMessage,
                        style: Flutter95.textStyle.copyWith(fontSize: 11),
                      ),
                    ],
                  ),
                ),
                if (isTransferring || st.nfcMode == NfcMode.armedInspect) ...[
                  const SizedBox(width: 6),
                  Button95(
                    height: 28,
                    padding: const EdgeInsets.symmetric(horizontal: 10),
                    onTap: _controller.cancelTransfer,
                    child: const Center(child: Text('Cancel')),
                  ),
                ],
              ],
            ),
            if (isTransferring) ...[
              const SizedBox(height: 8),
              Win95ProgressBar(percent: st.progressPercent),
              if (st.signalPercent > 0) ...[
                const SizedBox(height: 4),
                Text(
                  'NFC Signal Strength: ${st.signalPercent}%',
                  style: Flutter95.textStyle.copyWith(
                    fontSize: 11,
                    fontFamily: 'monospace',
                  ),
                ),
              ],
            ],
          ],
        ),
      ),
    );
  }

  Widget _buildDisplayTab(WinkWinkState st, PanelInfo panel) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Text(
          'Screen Model (auto-detected on tap):',
          style: Flutter95.textStyle.copyWith(
            fontSize: 12,
            fontWeight: FontWeight.bold,
          ),
        ),
        const SizedBox(height: 4),
        Win95SelectBox<String>(
          valueLabel: panel.displayName,
          items: _controller.panels
              .map(
                (p) => MenuItem95<String>(
                  value: p.id,
                  label: '${p.displayName} (${p.width}×${p.height})',
                ),
              )
              .toList(growable: false),
          onSelected: _controller.selectPanel,
        ),
        const SizedBox(height: 4),
        Text(
          '${panel.width}×${panel.height} px • ${panel.colorModel}',
          style: Flutter95.textStyle.copyWith(
            fontSize: 11,
            color: Flutter95.grays[3],
          ),
        ),
        if (panel.palettes.length > 1) ...[
          const SizedBox(height: 10),
          Win95GroupBox(
            title: 'Color Palette',
            padding: const EdgeInsets.fromLTRB(10, 12, 10, 6),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: List.generate(panel.palettes.length, (idx) {
                final pal = panel.palettes[idx];
                return Win95RadioOption(
                  selected: st.options.paletteIndex == idx,
                  label: pal.name,
                  onTap: () => _controller.updateOptions(paletteIndex: idx),
                  trailing: Row(
                    mainAxisSize: MainAxisSize.min,
                    children: pal.colors
                        .map(
                          (c) => Container(
                            width: 10,
                            height: 10,
                            margin: const EdgeInsets.only(left: 2),
                            decoration: BoxDecoration(
                              color: c,
                              border:
                                  Border.all(color: Flutter95.black, width: 1),
                            ),
                          ),
                        )
                        .toList(growable: false),
                  ),
                );
              }),
            ),
          ),
        ],
        const SizedBox(height: 10),
        Win95GroupBox(
          title: 'Image Fit Mode',
          padding: const EdgeInsets.fromLTRB(10, 12, 10, 6),
          child: Wrap(
            spacing: 16,
            runSpacing: 2,
            children: _controller.fitModes
                .map(
                  (fm) => Win95RadioOption(
                    selected: st.options.fitMode == fm.id,
                    label: fm.label,
                    onTap: () => _controller.updateOptions(fitMode: fm.id),
                  ),
                )
                .toList(growable: false),
          ),
        ),
        const SizedBox(height: 10),
        Win95GroupBox(
          title: 'Dither Algorithm',
          padding: const EdgeInsets.fromLTRB(10, 12, 10, 6),
          child: LayoutBuilder(
            builder: (context, constraints) {
              final twoCol = constraints.maxWidth >= 260;
              final itemW = twoCol
                  ? (constraints.maxWidth - 10) / 2
                  : constraints.maxWidth;
              return Wrap(
                spacing: 10,
                runSpacing: 2,
                children: _controller.algorithms
                    .map(
                      (alg) => SizedBox(
                        width: itemW,
                        child: Win95RadioOption(
                          selected: st.options.algorithm == alg.id,
                          label: alg.label,
                          onTap: () =>
                              _controller.updateOptions(algorithm: alg.id),
                        ),
                      ),
                    )
                    .toList(growable: false),
              );
            },
          ),
        ),
      ],
    );
  }

  Widget _buildAdjustTab(WinkWinkState st) {
    final opts = st.options;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Win95Slider(
          label: 'Brightness',
          valueText: '${opts.brightness >= 0 ? '+' : ''}${opts.brightness}',
          value: opts.brightness.toDouble(),
          min: -50,
          max: 50,
          divisions: 10,
          onChanged: (v) => _controller.updateOptions(brightness: v.round()),
        ),
        const SizedBox(height: 6),
        Win95Slider(
          label: 'Contrast',
          valueText: '${(opts.contrast * 100).round()}%',
          value: opts.contrast,
          min: 0.2,
          max: 2.0,
          divisions: 9,
          onChanged: (v) => _controller.updateOptions(contrast: v),
        ),
        const SizedBox(height: 6),
        Win95Slider(
          label: 'Saturation',
          valueText: '${(opts.saturation * 100).round()}%',
          value: opts.saturation,
          min: 0.0,
          max: 2.0,
          divisions: 10,
          onChanged: (v) => _controller.updateOptions(saturation: v),
        ),
        const SizedBox(height: 6),
        Win95Slider(
          label: 'Dither Strength',
          valueText: '${(opts.ditherStrength * 100).round()}%',
          value: opts.ditherStrength,
          min: 0.0,
          max: 1.0,
          divisions: 10,
          onChanged: (v) => _controller.updateOptions(ditherStrength: v),
        ),
        const Divider95(),
        Row(
          mainAxisAlignment: MainAxisAlignment.spaceBetween,
          children: [
            Text(
              'Rotation: ${opts.rotationDegrees}°',
              style: Flutter95.textStyle.copyWith(fontSize: 12),
            ),
            Row(
              children: [
                Button95(
                  height: 28,
                  padding: const EdgeInsets.symmetric(horizontal: 10),
                  onTap: st.hasImage ? _controller.rotate90 : null,
                  child: const Center(child: Text('Rotate 90°')),
                ),
                const SizedBox(width: 6),
                Button95(
                  height: 28,
                  padding: const EdgeInsets.symmetric(horizontal: 10),
                  onTap: _controller.resetAdjustments,
                  child: const Center(child: Text('Reset')),
                ),
              ],
            ),
          ],
        ),
      ],
    );
  }

  Widget _buildTagInfoTab(WinkWinkState st) {
    final diag = st.lastDiagnostics;
    if (diag == null) {
      return Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Elevation95(
            type: Elevation95Type.down,
            child: Container(
              color: Flutter95.white,
              padding: const EdgeInsets.all(14),
              child: Column(
                children: [
                  const Win95PixelIcon(kind: Win95IconKind.nfc, size: 28),
                  const SizedBox(height: 8),
                  Text(
                    'No keychain scanned yet.',
                    style: Flutter95.textStyle
                        .copyWith(fontWeight: FontWeight.bold),
                  ),
                  const SizedBox(height: 4),
                  Text(
                    'Press Inspect Tag and hold your NFC e-ink keychain to the back of your phone to read its firmware, FastLZ window, EEPROM size, and panel ID.',
                    textAlign: TextAlign.center,
                    style: Flutter95.textStyle.copyWith(
                      fontSize: 11,
                      color: Flutter95.grays[3],
                    ),
                  ),
                ],
              ),
            ),
          ),
          const SizedBox(height: 10),
          Align(
            alignment: Alignment.centerRight,
            child: Button95(
              height: 30,
              padding: const EdgeInsets.symmetric(horizontal: 14),
              onTap: st.nfcMode == NfcMode.transferring
                  ? null
                  : _controller.armInspect,
              child: const Center(child: Text('Inspect Keychain Tag')),
            ),
          ),
        ],
      );
    }

    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Elevation95(
          type: Elevation95Type.down,
          child: Container(
            color: Flutter95.white,
            padding: const EdgeInsets.all(8),
            child: Column(
              children: [
                _DiagRow(
                  label: 'Detected Panel',
                  value: diag.detectedPanelName ?? 'Unknown',
                ),
                _DiagRow(label: 'Tag UID', value: diag.uidHex),
                _DiagRow(
                  label: 'Firmware',
                  value: '${diag.deviceName} (API ${diag.apiVersion})',
                ),
                _DiagRow(
                  label: 'FastLZ1',
                  value: diag.compressionSupported
                      ? 'Enabled (${diag.compressionWindowSize} B window)'
                      : 'Off',
                ),
                _DiagRow(
                  label: 'EEPROM',
                  value: '${diag.eepromSizeBytes} B',
                ),
                _DiagRow(
                  label: 'Serial (SN)',
                  value: diag.snAscii.isEmpty ? 'n/a' : diag.snAscii,
                ),
                _DiagRow(
                  label: 'Batch Auth',
                  value: diag.hasKnownAuthCode
                      ? 'Known (${diag.snHead})'
                      : 'Default / Custom',
                  isLast: true,
                ),
              ],
            ),
          ),
        ),
        const SizedBox(height: 8),
        Row(
          mainAxisAlignment: MainAxisAlignment.end,
          children: [
            Button95(
              height: 28,
              padding: const EdgeInsets.symmetric(horizontal: 12),
              onTap: st.nfcMode == NfcMode.transferring
                  ? null
                  : _controller.armInspect,
              child: const Center(child: Text('Re-Inspect Tag')),
            ),
          ],
        ),
      ],
    );
  }

  Widget _buildLogTab(WinkWinkState st) {
    final entries =
        st.logs.length > 60 ? st.logs.sublist(st.logs.length - 60) : st.logs;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Elevation95(
          type: Elevation95Type.down,
          child: Container(
            color: Flutter95.white,
            constraints: const BoxConstraints(minHeight: 140, maxHeight: 220),
            padding: const EdgeInsets.all(6),
            child: entries.isEmpty
                ? Text(
                    'No protocol events yet.',
                    style: Flutter95.textStyle.copyWith(
                      fontSize: 11,
                      fontFamily: 'monospace',
                      color: Flutter95.grays[3],
                    ),
                  )
                : ListView.builder(
                    shrinkWrap: true,
                    itemCount: entries.length,
                    itemBuilder: (context, index) {
                      return Padding(
                        padding: const EdgeInsets.only(bottom: 2),
                        child: Text(
                          entries[index],
                          style: Flutter95.textStyle.copyWith(
                            fontSize: 11,
                            fontFamily: 'monospace',
                            height: 1.25,
                          ),
                        ),
                      );
                    },
                  ),
          ),
        ),
        const SizedBox(height: 8),
        Row(
          mainAxisAlignment: MainAxisAlignment.spaceBetween,
          children: [
            Text(
              '${st.logs.length} event(s)',
              style: Flutter95.textStyle.copyWith(
                fontSize: 11,
                color: Flutter95.grays[3],
              ),
            ),
            Button95(
              height: 26,
              padding: const EdgeInsets.symmetric(horizontal: 10),
              onTap: st.logs.isEmpty ? null : _controller.clearLogs,
              child: const Center(child: Text('Clear Log')),
            ),
          ],
        ),
      ],
    );
  }

  String _statusBarModeText(WinkWinkState st) {
    return switch (st.nfcMode) {
      NfcMode.idle => st.hasImage ? 'Ready to flash' : 'Idle',
      NfcMode.armedInspect => 'Waiting for keychain (Inspect)',
      NfcMode.transferring => 'Flashing ${st.progressPercent}%',
      NfcMode.success => 'Transfer complete',
      NfcMode.error => 'Error',
    };
  }
}

class _NfcAlertBanner extends StatelessWidget {
  const _NfcAlertBanner({
    required this.message,
    this.actionLabel,
    this.onAction,
  });

  final String message;
  final String? actionLabel;
  final VoidCallback? onAction;

  @override
  Widget build(BuildContext context) {
    return Elevation95(
      type: Elevation95Type.down,
      child: Container(
        color: Flutter95.tooltipBackground,
        padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 6),
        child: Row(
          children: [
            const Win95PixelIcon(kind: Win95IconKind.warning, size: 18),
            const SizedBox(width: 8),
            Expanded(
              child: Text(
                message,
                style: Flutter95.textStyle.copyWith(
                  fontSize: 12,
                  fontWeight: FontWeight.bold,
                ),
              ),
            ),
            if (actionLabel != null && onAction != null) ...[
              const SizedBox(width: 6),
              Button95(
                height: 26,
                padding: const EdgeInsets.symmetric(horizontal: 8),
                onTap: onAction,
                child: Center(
                  child: Text(
                    actionLabel!,
                    style: Flutter95.textStyle.copyWith(fontSize: 11),
                  ),
                ),
              ),
            ],
          ],
        ),
      ),
    );
  }
}

class _DiagRow extends StatelessWidget {
  const _DiagRow({
    required this.label,
    required this.value,
    this.isLast = false,
  });

  final String label;
  final String value;
  final bool isLast;

  @override
  Widget build(BuildContext context) {
    return Container(
      padding: const EdgeInsets.symmetric(vertical: 4),
      decoration: isLast
          ? null
          : BoxDecoration(
              border: Border(
                bottom: BorderSide(color: Flutter95.grays[1], width: 1),
              ),
            ),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          SizedBox(
            width: 102,
            child: Text(
              label,
              style: Flutter95.textStyle.copyWith(
                fontSize: 11,
                fontWeight: FontWeight.bold,
                color: Flutter95.grays[3],
              ),
            ),
          ),
          Expanded(
            child: Text(
              value,
              style: Flutter95.textStyle.copyWith(
                fontSize: 11,
                fontFamily: 'monospace',
              ),
            ),
          ),
        ],
      ),
    );
  }
}
