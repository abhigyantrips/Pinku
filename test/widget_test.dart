import 'dart:async';

import 'package:flutter_test/flutter_test.dart';
import 'package:winkwink/main.dart';
import 'package:winkwink/screens/home_screen.dart';
import 'package:winkwink/services/winkwink_service.dart';
// ignore: deprecated_member_use
import 'package:flutter/material.dart';

class _FakeWinkWinkClient implements WinkWinkBridgeClient {
  final StreamController<dynamic> _controller = StreamController.broadcast();
  final List<String> calls = [];

  @override
  Stream<dynamic> get events => _controller.stream;

  @override
  Future<Map<Object?, Object?>?> getInitialState() async => null;

  @override
  Future<void> armInspect() async => calls.add('armInspect');

  @override
  Future<void> cancelTransfer() async => calls.add('cancelTransfer');

  @override
  Future<void> clearLogs() async => calls.add('clearLogs');

  @override
  Future<void> openNfcSettings() async => calls.add('openNfcSettings');

  @override
  Future<void> pickImage() async => calls.add('pickImage');

  @override
  Future<void> resetAdjustments() async => calls.add('resetAdjustments');

  @override
  Future<void> selectPanel(String panelId) async =>
      calls.add('selectPanel:$panelId');

  @override
  Future<void> updateCustomPassword(String value) async =>
      calls.add('updateCustomPassword:$value');

  @override
  Future<void> updateOptions(Map<String, Object?> patch) async =>
      calls.add('updateOptions:${patch.keys.join(",")}');

  @override
  Future<void> updateSkipSignalWait(bool skip) async =>
      calls.add('updateSkipSignalWait:$skip');

  void emitState(Map<String, Object?> state) {
    _controller.add({'type': 'state', 'state': state});
  }

  void dispose() {
    _controller.close();
  }
}

void main() {
  testWidgets('WinkWink 95 renders window chrome, tabs, and triggers actions',
      (WidgetTester tester) async {
    final fake = _FakeWinkWinkClient();
    addTearDown(fake.dispose);
    final controller = WinkWinkController(client: fake);
    addTearDown(controller.dispose);

    await tester.pumpWidget(
      MaterialApp(
        home: WinkWinkHomeScreen(controller: controller),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('Pinku (NFC E-Ink Flasher)'), findsOneWidget);
    expect(find.text('File'), findsNothing);
    expect(find.text('Tools'), findsOneWidget);
    expect(find.text('Help'), findsOneWidget);
    expect(find.text('Pick Image...'), findsOneWidget);
    expect(find.text('Inspect'), findsOneWidget);
    expect(find.text('Display'), findsOneWidget);
    expect(find.text('Adjust'), findsOneWidget);
    expect(find.text('Tag Info'), findsOneWidget);

    await tester.tap(find.text('Pick Image...'));
    await tester.pump();
    expect(fake.calls, contains('pickImage'));

    await tester.tap(find.text('Inspect'));
    await tester.pump();
    expect(fake.calls, contains('armInspect'));

    // Switch to Adjust tab and verify sliders appear
    await tester.tap(find.text('Adjust'));
    await tester.pumpAndSettle();
    expect(find.text('Brightness'), findsOneWidget);
    expect(find.text('Contrast'), findsOneWidget);
    expect(find.text('Saturation'), findsOneWidget);
    expect(find.text('Dither Strength'), findsOneWidget);

    // Switch to Tag Info tab and push diagnostics event
    await tester.tap(find.text('Tag Info'));
    await tester.pumpAndSettle();
    expect(find.text('No keychain scanned yet.'), findsOneWidget);

    fake.emitState({
      'nfcSupported': true,
      'nfcEnabled': true,
      'hasImage': false,
      'selectedPanelId': 'E0154A66',
      'nfcMode': 'SUCCESS',
      'statusMessage': 'Detected 1.54" 4-Color (E0154A66)',
      'lastDiagnostics': {
        'uidHex': '04AABBCCDD',
        'deviceName': 'TNEPD-KEYCHAIN',
        'apiVersion': '1.6.5',
        'compressionSupported': true,
        'compressionWindowSize': 2048,
        'eepromSizeBytes': 32768,
        'authRequired': true,
        'signalMeasureSupported': true,
        'snAscii': '11DP11q0001',
        'snHead': 'DP11q',
        'detectedPanelId': 'E0154A66',
        'detectedPanelName': '1.54" 4-Color (E0154A66)',
        'hasKnownAuthCode': true,
      },
      'logs': ['--- Inspecting NFC tag ---', 'SN: 11DP11q0001'],
    });
    await tester.pumpAndSettle();
    expect(find.text('04AABBCCDD'), findsOneWidget);
    expect(find.text('TNEPD-KEYCHAIN (API 1.6.5)'), findsOneWidget);

    // Switch to Log tab
    await tester.tap(find.text('Log (2)'));
    await tester.pumpAndSettle();
    expect(find.text('SN: 11DP11q0001'), findsOneWidget);

    // Image loaded -> no Ready to Flash button in tap area
    fake.emitState({
      'nfcSupported': true,
      'nfcEnabled': true,
      'hasImage': true,
      'selectedPanelId': 'E0154A66',
      'nfcMode': 'IDLE',
      'statusMessage': 'Image loaded (200×200). Hold keychain to phone to flash.',
    });
    await tester.pumpAndSettle();
    expect(find.text('Ready — tap keychain to phone to flash'), findsOneWidget);
    expect(find.text('Ready to Flash (Tap Keychain)'), findsNothing);

    // Armed inspect mode -> Cancel button dismisses inspect mode
    fake.emitState({
      'nfcSupported': true,
      'nfcEnabled': true,
      'hasImage': true,
      'selectedPanelId': 'E0154A66',
      'nfcMode': 'ARMED_INSPECT',
      'statusMessage': 'Hold keychain to back of phone to read specs…',
    });
    await tester.pumpAndSettle();
    expect(find.text('Cancel'), findsOneWidget);
    await tester.tap(find.text('Cancel'));
    await tester.pump();
    expect(fake.calls, contains('cancelTransfer'));

    // Tap Tools button in top bar -> Advanced Protocol Options dialog
    await tester.tap(find.text('Tools'));
    await tester.pumpAndSettle();
    expect(find.text('Skip NFC signal warm-up check'), findsOneWidget);
    expect(find.text('NFC Settings...'), findsOneWidget);
    await tester.tap(find.text('OK'));
    await tester.pumpAndSettle();

    // Tap Help button in top bar -> About dialog
    await tester.tap(find.text('Help'));
    await tester.pumpAndSettle();
    expect(find.text('Pinku  v1.0.0'), findsOneWidget);
    await tester.tap(find.text('OK'));
    await tester.pumpAndSettle();
  });

  testWidgets('WinkWinkApp smoke test builds without errors',
      (WidgetTester tester) async {
    await tester.pumpWidget(const WinkWinkApp());
    await tester.pump();
    expect(find.text('Pinku (NFC E-Ink Flasher)'), findsOneWidget);
  });
}
