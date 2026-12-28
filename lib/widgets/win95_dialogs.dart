// ignore: deprecated_member_use
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter95/flutter95.dart';

import '../services/winkwink_service.dart';
import 'win95_widgets.dart';

Future<void> showAdvancedSettingsDialog95(
  BuildContext context,
  WinkWinkController controller,
) {
  return showDialog<void>(
    context: context,
    builder: (ctx) => _AdvancedSettingsDialog(controller: controller),
  );
}

class _AdvancedSettingsDialog extends StatefulWidget {
  const _AdvancedSettingsDialog({required this.controller});

  final WinkWinkController controller;

  @override
  State<_AdvancedSettingsDialog> createState() =>
      _AdvancedSettingsDialogState();
}

class _AdvancedSettingsDialogState extends State<_AdvancedSettingsDialog> {
  late final TextEditingController _pwdController;

  @override
  void initState() {
    super.initState();
    _pwdController =
        TextEditingController(text: widget.controller.state.customPasswordHex);
  }

  @override
  void dispose() {
    _pwdController.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return ListenableBuilder(
      listenable: widget.controller,
      builder: (context, _) {
        final st = widget.controller.state;
        return Win95DialogFrame(
          title: 'Advanced Protocol Options',
          icon: Win95IconKind.nfc,
          body: SingleChildScrollView(
            child: Column(
              mainAxisSize: MainAxisSize.min,
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                Win95GroupBox(
                  title: 'NFC Transfer Behavior',
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Checkbox95(
                        key: ValueKey('skip_${st.skipSignalWait}'),
                        value: st.skipSignalWait,
                        label: 'Skip NFC signal warm-up check',
                        onChanged: (checked) {
                          widget.controller.updateSkipSignalWait(checked);
                        },
                      ),
                      const SizedBox(height: 6),
                      Text(
                        'Proceed straight to image transfer without waiting for capacitor signal lock.',
                        style: Flutter95.textStyle.copyWith(
                          fontSize: 11,
                          color: Flutter95.grays[3],
                        ),
                      ),
                    ],
                  ),
                ),
                const SizedBox(height: 10),
                Win95GroupBox(
                  title: 'Handshake Code Override',
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: [
                      Text(
                        'Custom 30-hex handshake code (optional):',
                        style: Flutter95.textStyle.copyWith(fontSize: 12),
                      ),
                      const SizedBox(height: 6),
                      TextField95(
                        controller: _pwdController,
                        inputFormatters: [
                          FilteringTextInputFormatter.allow(
                            RegExp(r'[0-9a-fA-F]'),
                          ),
                          LengthLimitingTextInputFormatter(30),
                        ],
                        onChanged: (value) {
                          widget.controller.updateCustomPassword(value);
                        },
                      ),
                      const SizedBox(height: 4),
                      Row(
                        mainAxisAlignment: MainAxisAlignment.spaceBetween,
                        children: [
                          Text(
                            'Leave blank to auto-select by SN (${st.customPasswordHex.length}/30)',
                            style: Flutter95.textStyle.copyWith(
                              fontSize: 11,
                              color: Flutter95.grays[3],
                            ),
                          ),
                          if (st.customPasswordHex.isNotEmpty)
                            Button95(
                              height: 24,
                              padding:
                                  const EdgeInsets.symmetric(horizontal: 8),
                              onTap: () {
                                _pwdController.clear();
                                widget.controller.updateCustomPassword('');
                              },
                              child: Text(
                                'Clear',
                                style:
                                    Flutter95.textStyle.copyWith(fontSize: 11),
                              ),
                            ),
                        ],
                      ),
                    ],
                  ),
                ),
                const SizedBox(height: 10),
                Elevation95(
                  type: Elevation95Type.down,
                  child: Container(
                    color: Flutter95.tooltipBackground,
                    padding: const EdgeInsets.all(8),
                    child: Text(
                      'Privacy Guarantee: Pinku requests ONLY android.permission.NFC — zero internet, storage, camera, Bluetooth, or location permissions.',
                      style: Flutter95.textStyle.copyWith(fontSize: 11),
                    ),
                  ),
                ),
                const SizedBox(height: 12),
                Row(
                  mainAxisAlignment: MainAxisAlignment.spaceBetween,
                  children: [
                    Button95(
                      padding: const EdgeInsets.symmetric(horizontal: 10),
                      onTap: () {
                        widget.controller.openNfcSettings();
                      },
                      child: const Center(child: Text('NFC Settings...')),
                    ),
                    Button95(
                      onTap: () => Navigator.of(context).pop(),
                      child: const Center(child: Text('OK')),
                    ),
                  ],
                ),
              ],
            ),
          ),
        );
      },
    );
  }
}

Future<void> showAboutDialog95(BuildContext context) {
  return showDialog<void>(
    context: context,
    builder: (ctx) {
      return Win95DialogFrame(
        title: 'About Pinku',
        icon: Win95IconKind.paint,
        body: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Row(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                const Win95PixelIcon(kind: Win95IconKind.paint, size: 40),
                const SizedBox(width: 12),
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(
                        'Pinku  v1.0.0',
                        style: Flutter95.textStyle.copyWith(
                          fontWeight: FontWeight.bold,
                          fontSize: 14,
                        ),
                      ),
                      const SizedBox(height: 2),
                      Text(
                        'FOSS Offline NFC E-Ink Keychain Flasher',
                        style: Flutter95.textStyle.copyWith(fontSize: 12),
                      ),
                    ],
                  ),
                ),
              ],
            ),
            const Divider95(),
            Text(
              'Clean-room open-source replacement for TNEPD / LaiTuShow 1.54" passive NFC e-paper keychains.',
              style: Flutter95.textStyle.copyWith(fontSize: 12),
            ),
            const SizedBox(height: 8),
            Elevation95(
              type: Elevation95Type.down,
              child: Container(
                color: Flutter95.white,
                padding: const EdgeInsets.all(8),
                child: Text(
                  '• Single permission: android.permission.NFC\n'
                  '• Zero telemetry, zero vendor .so blobs\n'
                  '• 100% offline FastLZ1 + multi-color dithering\n'
                  '• Auto-detects 2C / 3C / 4C / Spectra 6 panels',
                  style: Flutter95.textStyle.copyWith(fontSize: 11, height: 1.4),
                ),
              ),
            ),
            const SizedBox(height: 12),
            Row(
              mainAxisAlignment: MainAxisAlignment.end,
              children: [
                Button95(
                  onTap: () => Navigator.of(ctx).pop(),
                  child: const Text('OK'),
                ),
              ],
            ),
          ],
        ),
      );
    },
  );
}
