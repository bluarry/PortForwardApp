import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:flutter/services.dart';

class IosForwarding {
  final _storage = const MethodChannel('port_forward/ios');
  final _listeners = IosListeners();
  bool _foreground = true;

  void stop() => _listeners.stop();

  void setForeground(bool foreground) {
    _foreground = foreground;
    if (!foreground) stop();
  }

  Future<T?> invoke<T>(String method, [Object? arguments]) async {
    try {
      return await _call(method, arguments) as T?;
    } on SocketException {
      throw PlatformException(
        code: 'listen_failed',
        message: '无法启动转发，请确认监听 IP、端口和本地网络权限。',
      );
    } on FormatException catch (error) {
      throw PlatformException(code: 'invalid', message: error.message);
    }
  }

  Future<Object?> _call(String method, Object? arguments) async {
    if (method == 'pickImport' || method == 'pickExport') {
      return _storage.invokeMethod<Object>(method, arguments);
    }
    if (method == 'stop') {
      stop();
      return false;
    }
    final json = await _storage.invokeMethod<String>('load');
    final data = json == null
        ? <String, Object?>{}
        : Map<String, Object?>.from(jsonDecode(json) as Map);
    final rules = ((data['rules'] as List?) ?? [])
        .map((item) => Map<String, Object?>.from(item as Map))
        .toList();
    switch (method) {
      case 'snapshot':
        return {
          'rules': rules,
          'running': _listeners.running,
          'startOnBoot': false,
          'darkTheme': data['darkTheme'] ?? false,
          'batteryExempt': false,
        };
      case 'start':
        if (!_foreground) return false;
        await _listeners.start(rules.where((rule) => rule['enabled'] == true));
        return _listeners.running;
      case 'setDarkTheme':
        data['darkTheme'] = arguments == true;
      default:
        if (_listeners.running) throw const FormatException('请先停止转发，再修改规则。');
        final nextId = rules.fold<int>(
          1,
          (next, rule) =>
              (rule['id'] as int) >= next ? (rule['id'] as int) + 1 : next,
        );
        switch (method) {
          case 'save':
            final rule = _validate(Map<String, Object?>.from(arguments as Map));
            final id = rule['id'];
            if (id == null) {
              rules.add({...rule, 'id': nextId});
            } else {
              final index = rules.indexWhere((rule) => rule['id'] == id);
              if (index < 0) throw const FormatException('该规则已不存在。');
              rules[index] = rule;
            }
          case 'enable':
            final values = arguments as Map;
            final rule = rules.firstWhere((rule) => rule['id'] == values['id']);
            if (values['enabled'] == true && rule['listenIp'] == '') {
              throw const FormatException('请先填写监听 IP。');
            }
            rule['enabled'] = values['enabled'] == true;
          case 'delete':
            rules.removeWhere((rule) => rule['id'] == arguments);
          case 'clear':
            rules.clear();
          case 'importRules':
            var id = nextId;
            final imported = (arguments as List).map((item) {
              return {
                ..._validate(
                  Map<String, Object?>.from(item as Map),
                  importing: true,
                ),
                'id': id++,
              };
            }).toList();
            rules.addAll(imported);
            await _storage.invokeMethod<void>(
              'store',
              jsonEncode({...data, 'rules': rules}),
            );
            return imported.length;
          default:
            throw const FormatException('不支持的操作。');
        }
    }
    await _storage.invokeMethod<void>(
      'store',
      jsonEncode({...data, 'rules': rules}),
    );
    return null;
  }

  Map<String, Object?> _validate(
    Map<String, Object?> rule, {
    bool importing = false,
  }) {
    final name = (rule['name'] as String?)?.trim() ?? '';
    final listenIp = (rule['listenIp'] as String?)?.trim() ?? '';
    final targetIp = (rule['targetIp'] as String?)?.trim() ?? '';
    final listenPort = rule['listenPort'];
    final targetPort = rule['targetPort'];
    if (name.isEmpty || (rule['tcp'] != true && rule['udp'] != true)) {
      throw const FormatException('请填写规则名称并选择协议。');
    }
    if (InternetAddress.tryParse(listenIp) == null &&
        !(importing && listenIp.isEmpty)) {
      throw const FormatException('请输入有效的监听 IP。');
    }
    if (InternetAddress.tryParse(targetIp) == null) {
      throw const FormatException('请输入有效的目标 IP。');
    }
    if (listenPort is! int ||
        listenPort < 1024 ||
        listenPort > 65535 ||
        targetPort is! int ||
        targetPort < 1 ||
        targetPort > 65535) {
      throw const FormatException('监听端口须在 1024～65535，目标端口须在 1～65535。');
    }
    return {
      'id': rule['id'],
      'name': name,
      'listenIp': listenIp,
      'listenPort': listenPort,
      'targetIp': targetIp,
      'targetPort': targetPort,
      'tcp': rule['tcp'] == true,
      'udp': rule['udp'] == true,
      'enabled': listenIp.isNotEmpty && rule['enabled'] == true,
    };
  }
}

class IosListeners {
  final Set<ServerSocket> _tcpListeners = {};
  final Set<Socket> _connections = {};
  final List<_UdpListener> _udpListeners = [];
  int _generation = 0;

  bool get running => _tcpListeners.isNotEmpty || _udpListeners.isNotEmpty;

  Future<void> start(Iterable<Map<String, Object?>> rules) async {
    if (running) return;
    if (rules.isEmpty) throw const FormatException('请先启用至少一条规则。');
    final generation = ++_generation;
    try {
      for (final rule in rules) {
        final local = InternetAddress(rule['listenIp'] as String);
        final destination = InternetAddress(rule['targetIp'] as String);
        final listenPort = rule['listenPort'] as int;
        final targetPort = rule['targetPort'] as int;
        if (rule['tcp'] == true) {
          final listener = await ServerSocket.bind(local, listenPort);
          if (generation != _generation) {
            await listener.close();
            return;
          }
          _tcpListeners.add(listener);
          listener.listen((client) {
            if (generation == _generation && _tcpListeners.contains(listener)) {
              unawaited(_relay(client, destination, targetPort));
            } else {
              client.destroy();
            }
          });
        }
        if (rule['udp'] == true) {
          final socket = await RawDatagramSocket.bind(local, listenPort);
          if (generation != _generation) {
            socket.close();
            return;
          }
          _udpListeners.add(_UdpListener(socket, destination, targetPort));
        }
      }
    } catch (_) {
      stop();
      rethrow;
    }
  }

  Future<void> _relay(Socket client, InternetAddress ip, int port) async {
    _connections.add(client);
    Socket? destination;
    try {
      final peer = await Socket.connect(
        ip,
        port,
        timeout: const Duration(seconds: 10),
      );
      if (!_connections.contains(client)) {
        peer.destroy();
        return;
      }
      destination = peer;
      _connections.add(peer);
      await Future.wait<void>([
        _pump(client, peer),
        _pump(peer, client),
      ], eagerError: true);
    } on SocketException {
      // A failing destination closes this client without closing the listener.
    } on StateError {
      // The app can stop while a connection is being established.
    } finally {
      client.destroy();
      _connections.remove(client);
      if (destination != null) {
        destination.destroy();
        _connections.remove(destination);
      }
    }
  }

  Future<void> _pump(Socket source, Socket destination) async {
    await destination.addStream(source);
    await destination.close();
  }

  void stop() {
    _generation++;
    for (final listener in _tcpListeners) {
      unawaited(listener.close());
    }
    for (final connection in _connections) {
      connection.destroy();
    }
    for (final listener in _udpListeners) {
      listener.close();
    }
    _tcpListeners.clear();
    _connections.clear();
    _udpListeners.clear();
  }
}

class _UdpListener {
  _UdpListener(this._listener, this._target, this._port) {
    _listener.listen((event) {
      if (event != RawSocketEvent.read) return;
      final packet = _listener.receive();
      if (packet != null) unawaited(_forward(packet));
    });
  }

  final RawDatagramSocket _listener;
  final InternetAddress _target;
  final int _port;
  final _peers = <String, Future<_UdpPeer>>{};
  bool _closed = false;

  Future<void> _forward(Datagram packet) async {
    final key = '${packet.address.address}:${packet.port}';
    if (_closed || (_peers.length >= 256 && !_peers.containsKey(key))) return;
    try {
      final peer = await _peers.putIfAbsent(key, () => _openPeer(key, packet));
      if (_closed) return;
      peer.timeout?.cancel();
      peer.timeout = Timer(const Duration(minutes: 1), () {
        _peers.remove(key);
        peer.socket.close();
      });
      peer.socket.send(packet.data, _target, _port);
    } on SocketException {
      _peers.remove(key);
    }
  }

  Future<_UdpPeer> _openPeer(String key, Datagram client) async {
    final any = _target.type == InternetAddressType.IPv4
        ? InternetAddress.anyIPv4
        : InternetAddress.anyIPv6;
    final socket = await RawDatagramSocket.bind(any, 0);
    if (_closed) {
      socket.close();
      throw const SocketException('UDP listener closed');
    }
    final peer = _UdpPeer(socket);
    socket.listen(
      (event) {
        if (event == RawSocketEvent.read) {
          final reply = socket.receive();
          if (!_closed &&
              reply != null &&
              reply.address == _target &&
              reply.port == _port) {
            _listener.send(reply.data, client.address, client.port);
          }
        }
      },
      onError: (Object _) {
        _peers.remove(key);
        peer.close();
      },
    );
    return peer;
  }

  void close() {
    _closed = true;
    _listener.close();
    for (final pending in _peers.values) {
      unawaited(
        pending.then<void>((peer) => peer.close(), onError: (Object _) {}),
      );
    }
    _peers.clear();
  }
}

class _UdpPeer {
  _UdpPeer(this.socket);
  final RawDatagramSocket socket;
  Timer? timeout;

  void close() {
    timeout?.cancel();
    socket.close();
  }
}
