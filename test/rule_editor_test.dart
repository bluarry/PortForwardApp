import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:port_forward_app/main.dart';

void main() {
  testWidgets('规则编辑验证并保存手动输入的监听 IP', (tester) async {
    tester.view.devicePixelRatio = 1;
    tester.view.physicalSize = const Size(720, 1000);
    addTearDown(tester.view.resetDevicePixelRatio);
    addTearDown(tester.view.resetPhysicalSize);

    const channel = MethodChannel('port_forward/android');
    final messenger = tester.binding.defaultBinaryMessenger;
    Map<Object?, Object?>? saved;
    messenger.setMockMethodCallHandler(channel, (call) async {
      if (call.method == 'save') {
        saved = call.arguments as Map;
        return null;
      }
      expect(call.method, 'snapshot');
      return {
        'rules': [],
        'running': false,
        'startOnBoot': false,
        'darkTheme': false,
        'batteryExempt': false,
      };
    });
    addTearDown(() => messenger.setMockMethodCallHandler(channel, null));

    await tester.pumpWidget(const ForwardingApp());
    await tester.pumpAndSettle();
    await tester.tap(find.text('新建规则'));
    await tester.pumpAndSettle();

    final fields = find.byType(TextFormField);
    expect(fields, findsNWidgets(5));
    await tester.enterText(fields.at(0), '网页');
    await tester.enterText(fields.at(1), 'invalid');
    await tester.enterText(fields.at(2), '8080');
    await tester.enterText(fields.at(3), '192.168.1.50');
    await tester.enterText(fields.at(4), '80');
    await tester.tap(find.text('保存规则'));
    await tester.pumpAndSettle();
    expect(find.text('请输入有效的 IP 地址'), findsOneWidget);
    expect(saved, isNull);

    await tester.enterText(fields.at(1), '0.0.0.0');
    await tester.tap(find.text('保存规则'));
    await tester.pumpAndSettle();
    expect(saved?['listenIp'], '0.0.0.0');
    expect(saved?['listenPort'], 8080);
    expect(saved?['targetIp'], '192.168.1.50');
  });
}
