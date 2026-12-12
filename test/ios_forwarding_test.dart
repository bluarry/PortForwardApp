import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:port_forward_app/ios_forwarding.dart';

Future<int> freeTcpPort() async {
  final socket = await ServerSocket.bind(InternetAddress.loopbackIPv4, 0);
  final port = socket.port;
  await socket.close();
  return port;
}

void main() {
  final ip = InternetAddress.loopbackIPv4;

  test('TCP can connect after a failed upstream connection', () async {
    final port = await freeTcpPort();
    final targetPort = await freeTcpPort();
    final forwarding = IosListeners();
    addTearDown(forwarding.stop);
    await forwarding.start([
      {
        'listenIp': ip.address,
        'listenPort': port,
        'targetIp': ip.address,
        'targetPort': targetPort,
        'tcp': true,
      },
    ]);

    final refused = await Socket.connect(ip, port);
    addTearDown(refused.destroy);
    await refused.drain<void>().timeout(const Duration(seconds: 4));

    final target = await ServerSocket.bind(ip, targetPort);
    addTearDown(target.close);
    target.listen((socket) {
      socket.writeln('forwarded');
      unawaited(socket.close());
    });

    final client = await Socket.connect(ip, port);
    addTearDown(client.destroy);
    expect(
      await utf8.decoder
          .bind(client)
          .transform(const LineSplitter())
          .first
          .timeout(const Duration(seconds: 4)),
      'forwarded',
    );
    forwarding.stop();
    expect(forwarding.running, isFalse);
  });

  test('UDP returns the destination response to its client', () async {
    final reserve = await RawDatagramSocket.bind(ip, 0);
    final port = reserve.port;
    reserve.close();
    final target = await RawDatagramSocket.bind(ip, 0);
    addTearDown(target.close);
    target.listen((event) {
      if (event != RawSocketEvent.read) return;
      final packet = target.receive()!;
      target.send(packet.data, packet.address, packet.port);
    });
    final forwarding = IosListeners();
    addTearDown(forwarding.stop);
    await forwarding.start([
      {
        'listenIp': ip.address,
        'listenPort': port,
        'targetIp': ip.address,
        'targetPort': target.port,
        'udp': true,
      },
    ]);
    final client = await RawDatagramSocket.bind(ip, 0);
    addTearDown(client.close);
    final reply = client
        .where((event) => event == RawSocketEvent.read)
        .map((_) => utf8.decode(client.receive()!.data))
        .first;
    client.send(utf8.encode('datagram'), ip, port);
    expect(await reply.timeout(const Duration(seconds: 4)), 'datagram');
  });
}
