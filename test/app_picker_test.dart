import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:lockfeed/app/native.dart';
import 'package:lockfeed/app/theme.dart';
import 'package:lockfeed/ui/app_picker.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  const channel = MethodChannel('lockfeed/native');
  final messenger = TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;
  final apps = <Map<String, String>>[];

  setUp(() {
    apps
      ..clear()
      ..add({'package': 'com.example.first', 'label': 'First App'});
    messenger.setMockMethodCallHandler(channel, (call) async {
      if (call.method == 'getInstalledApps') return List<Map<String, String>>.of(apps);
      return null;
    });
  });

  tearDown(() {
    messenger.setMockMethodCallHandler(channel, null);
  });

  testWidgets('picker refreshes cached installed apps so newly installed apps appear', (tester) async {
    // Populate Native._apps cache before the picker opens.
    final initial = await Native.installedApps();
    expect(initial.map((a) => a.package), ['com.example.first']);

    // Simulate a new app installed while LockFeed is open.
    apps.add({'package': 'com.example.second', 'label': 'New App'});

    await tester.pumpWidget(
      MaterialApp(
        theme: kLightTheme,
        home: Scaffold(
          body: AppPickerList(selected: const {}, onChanged: (_) {}),
        ),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('First App'), findsOneWidget);
    expect(find.text('New App'), findsOneWidget);
  });
}
