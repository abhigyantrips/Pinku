// flutter95 1.5.0 uses Flutter's legacy material library internally (showMenu/Material).
// ignore: deprecated_member_use
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter95/flutter95.dart';

import 'screens/home_screen.dart';

Future<void> main() async {
  WidgetsFlutterBinding.ensureInitialized();
  await SystemChrome.setPreferredOrientations([
    DeviceOrientation.portraitUp,
  ]);
  SystemChrome.setSystemUIOverlayStyle(
    const SystemUiOverlayStyle(
      statusBarColor: Flutter95.headerDark,
      statusBarIconBrightness: Brightness.light,
      systemNavigationBarColor: Color(0xFFD2D2D2),
      systemNavigationBarIconBrightness: Brightness.dark,
    ),
  );
  runApp(const WinkWinkApp());
}

class WinkWinkApp extends StatelessWidget {
  const WinkWinkApp({super.key});

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      title: 'Pinku',
      debugShowCheckedModeBanner: false,
      theme: ThemeData(
        scaffoldBackgroundColor: Flutter95.background,
        colorScheme: ColorScheme.fromSeed(seedColor: Flutter95.headerDark),
        pageTransitionsTheme: pageTransitions95,
      ),
      home: const WinkWinkHomeScreen(),
    );
  }
}
