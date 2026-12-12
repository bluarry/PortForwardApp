import 'dart:convert';
import 'dart:io';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_localizations/flutter_localizations.dart';

import 'ios_forwarding.dart';

const _android = MethodChannel('port_forward/android');
final _ios = Platform.isIOS ? IosForwarding() : null;

Future<T?> _invoke<T>(String method, [Object? arguments]) =>
    _ios?.invoke<T>(method, arguments) ??
    _android.invokeMethod<T>(method, arguments);

void main() => runApp(const ForwardingApp());

class ForwardingApp extends StatefulWidget {
  const ForwardingApp({super.key});

  @override
  State<ForwardingApp> createState() => _ForwardingAppState();
}

class _ForwardingAppState extends State<ForwardingApp>
    with WidgetsBindingObserver {
  List<Map<String, Object?>> _rules = [];
  bool _running = false;
  bool _loading = true;
  bool _busy = false;
  bool _startOnBoot = false;
  bool _dark = false;
  bool _batteryExempt = false;
  final _messages = GlobalKey<ScaffoldMessengerState>();

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    _android.setMethodCallHandler((call) async {
      if (!mounted) return;
      if (call.method == 'forwardingChanged') {
        setState(() => _running = call.arguments as bool);
      } else if (call.method == 'forwardingError') {
        _notify(call.arguments as String);
      }
    });
    _refresh().catchError((Object error) => _showError(error));
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.paused ||
        state == AppLifecycleState.detached) {
      _ios?.setForeground(false);
      if (_ios != null && mounted) setState(() => _running = false);
    }
    if (state == AppLifecycleState.resumed) _ios?.setForeground(true);
    if (state == AppLifecycleState.resumed && !_busy) {
      _refresh().catchError((Object error) => _showError(error));
    }
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    _android.setMethodCallHandler(null);
    super.dispose();
  }

  void _notify(String message) {
    final messenger = _messages.currentState;
    messenger?.hideCurrentSnackBar();
    messenger?.showSnackBar(SnackBar(content: Text(message)));
  }

  void _showError(Object error) {
    if (!mounted) return;
    setState(() => _loading = false);
    _notify(
      error is PlatformException ? error.message ?? '操作失败，请重试。' : '操作失败，请重试。',
    );
  }

  Future<void> _refresh() async {
    final snapshot = await _invoke<Map<Object?, Object?>>('snapshot');
    if (!mounted || snapshot == null) return;
    final data = Map<String, Object?>.from(snapshot);
    setState(() {
      _rules = (data['rules'] as List)
          .map((entry) => Map<String, Object?>.from(entry as Map))
          .toList();
      _running = data['running'] as bool;
      _startOnBoot = data['startOnBoot'] as bool;
      _dark = data['darkTheme'] as bool;
      _batteryExempt = data['batteryExempt'] as bool;
      _loading = false;
    });
  }

  Future<void> _perform(Future<void> Function() action) async {
    if (_busy) return;
    setState(() => _busy = true);
    try {
      await action();
      await _refresh();
    } catch (error) {
      _showError(error);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _edit(BuildContext context, [Map<String, Object?>? rule]) async {
    await Navigator.of(
      context,
    ).push<void>(MaterialPageRoute(builder: (_) => _RuleEditor(rule: rule)));
    await _refresh().catchError((Object error) => _showError(error));
  }

  Future<void> _delete(
    BuildContext context, [
    Map<String, Object?>? rule,
  ]) async {
    final confirmed = await showDialog<bool>(
      context: context,
      builder: (dialog) => AlertDialog(
        title: Text(rule == null ? '清空规则' : '删除规则'),
        content: Text(rule == null ? '确定删除所有转发规则？' : '确定删除「${rule['name']}」？'),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(dialog, false),
            child: const Text('取消'),
          ),
          FilledButton(
            onPressed: () => Navigator.pop(dialog, true),
            child: const Text('删除'),
          ),
        ],
      ),
    );
    if (confirmed == true && mounted) {
      await _perform(
        () => _invoke<void>(rule == null ? 'clear' : 'delete', rule?['id']),
      );
    }
  }

  Map<String, Object?> _readRule(Object? raw) {
    if (raw is! Map) throw const FormatException();
    if (!raw.containsKey('target')) return Map<String, Object?>.from(raw);
    final target = raw['target'];
    if (target is! Map) throw const FormatException();
    return {
      'name': raw['name'],
      'listenIp': raw['listenIp'],
      'legacyInterface': raw['fromInterfaceName'],
      'listenPort': raw['fromPort'],
      'targetIp': target['hostname'],
      'targetPort': target['port'],
      'tcp': raw['isTcp'],
      'udp': raw['isUdp'],
      'enabled': true,
    };
  }

  Future<void> _import() => _perform(() async {
    final source = await _invoke<String>('pickImport');
    if (source == null) return;
    late final List<Map<String, Object?>> entries;
    try {
      final decoded = jsonDecode(source);
      final rows = decoded is Map ? decoded['rules'] : decoded;
      if (rows is! List) throw const FormatException();
      entries = rows.map(_readRule).toList();
    } catch (_) {
      throw PlatformException(
        code: 'format',
        message: '文件格式无效，请选择转发规则的 JSON 备份。',
      );
    }
    final count = await _invoke<int>('importRules', entries);
    _notify('已导入 ${count ?? 0} 条规则。缺少监听 IP 的旧规则需手动补填。');
  });

  Future<void> _export() => _perform(() async {
    final rows = _rules
        .map(
          (rule) => Map.of(rule)
            ..remove('id')
            ..remove('resolvedIp'),
        )
        .toList();
    final content = const JsonEncoder.withIndent('  ').convert({'rules': rows});
    final success = await _invoke<bool>('pickExport', content);
    if (success == true) _notify('规则已导出。');
  });

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      title: '端口转发',
      debugShowCheckedModeBanner: false,
      locale: const Locale('zh', 'CN'),
      supportedLocales: const [Locale('zh', 'CN')],
      localizationsDelegates: GlobalMaterialLocalizations.delegates,
      scaffoldMessengerKey: _messages,
      theme: ThemeData(
        colorSchemeSeed: const Color(0xff2758b5),
        useMaterial3: true,
      ),
      darkTheme: ThemeData(
        colorSchemeSeed: const Color(0xff2758b5),
        brightness: Brightness.dark,
        useMaterial3: true,
      ),
      themeMode: _dark ? ThemeMode.dark : ThemeMode.light,
      home: Builder(builder: _home),
    );
  }

  Widget _home(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final enabledCount = _rules.where((rule) => rule['enabled'] == true).length;
    final canEdit = !_running && !_busy && !_loading;
    return Scaffold(
      appBar: AppBar(
        title: const Text('端口转发'),
        actions: [
          IconButton(
            tooltip: '设置',
            icon: const Icon(Icons.settings_outlined),
            onPressed: _loading ? null : () => _showSettings(context),
          ),
        ],
      ),
      floatingActionButton: FloatingActionButton.extended(
        onPressed: canEdit ? () => _edit(context) : null,
        icon: const Icon(Icons.add),
        label: const Text('新建规则'),
      ),
      body: SafeArea(
        child: Center(
          child: ConstrainedBox(
            constraints: const BoxConstraints(maxWidth: 760),
            child: ListView(
              padding: const EdgeInsets.fromLTRB(16, 12, 16, 100),
              children: [
                Card(
                  color: colors.secondaryContainer,
                  child: Padding(
                    padding: const EdgeInsets.all(20),
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(
                          _running ? '转发已启动' : '转发已停止',
                          style: Theme.of(context).textTheme.headlineSmall,
                        ),
                        const SizedBox(height: 4),
                        Text('已启用 $enabledCount 条规则'),
                        if (_ios != null)
                          const Text('iOS 上请保持应用在前台。切出应用或锁屏会停止转发。'),
                        const SizedBox(height: 12),
                        FilledButton.icon(
                          onPressed:
                              _busy ||
                                  _loading ||
                                  (!_running && enabledCount == 0)
                              ? null
                              : () => _perform(() async {
                                  final running = await _invoke<bool>(
                                    _running ? 'stop' : 'start',
                                  );
                                  if (mounted && running != null)
                                    setState(() => _running = running);
                                }),
                          icon: Icon(
                            _running
                                ? Icons.stop_rounded
                                : Icons.play_arrow_rounded,
                          ),
                          label: Text(_running ? '停止转发' : '开始转发'),
                        ),
                      ],
                    ),
                  ),
                ),
                const SizedBox(height: 18),
                Text('转发规则', style: Theme.of(context).textTheme.titleLarge),
                const SizedBox(height: 6),
                if (_loading)
                  const LinearProgressIndicator()
                else if (_rules.isEmpty)
                  const ListTile(
                    leading: Icon(Icons.alt_route_rounded),
                    title: Text('还没有转发规则'),
                    subtitle: Text('点击「新建规则」，填写本机监听 IP 和目标地址。'),
                  )
                else
                  ..._rules.map((rule) => _ruleCard(context, rule, canEdit)),
              ],
            ),
          ),
        ),
      ),
    );
  }

  Widget _ruleCard(
    BuildContext context,
    Map<String, Object?> rule,
    bool canEdit,
  ) {
    final listenIp = (rule['listenIp'] as String).isNotEmpty
        ? rule['listenIp'] as String
        : rule['resolvedIp'] as String? ?? '';
    final protocols = [
      if (rule['tcp'] == true) 'TCP',
      if (rule['udp'] == true) 'UDP',
    ].join(' / ');
    return Card(
      child: ListTile(
        title: Text(rule['name'] as String),
        onTap: canEdit ? () => _edit(context, rule) : null,
        subtitle: Text(
          [
            protocols,
            listenIp.isEmpty
                ? '待填写监听 IP'
                : '监听 ${_endpoint(listenIp, rule['listenPort'])}',
            '目标 ${_endpoint(rule['targetIp'] as String, rule['targetPort'])}',
          ].join('\n'),
        ),
        trailing: Row(
          mainAxisSize: MainAxisSize.min,
          children: [
            Switch(
              value: rule['enabled'] == true,
              onChanged:
                  canEdit && (listenIp.isNotEmpty || rule['enabled'] == true)
                  ? (value) => _perform(
                      () => _invoke<void>('enable', {
                        'id': rule['id'],
                        'enabled': value,
                      }),
                    )
                  : null,
            ),
            if (canEdit)
              PopupMenuButton<String>(
                tooltip: '规则操作',
                onSelected: (action) => action == 'edit'
                    ? _edit(context, rule)
                    : _delete(context, rule),
                itemBuilder: (_) => const [
                  PopupMenuItem(value: 'edit', child: Text('编辑')),
                  PopupMenuItem(value: 'delete', child: Text('删除')),
                ],
              ),
          ],
        ),
      ),
    );
  }

  String _endpoint(String ip, Object? port) =>
      ip.contains(':') ? '[$ip]:$port' : '$ip:$port';

  Future<void> _showSettings(BuildContext context) {
    return showModalBottomSheet<void>(
      context: context,
      showDragHandle: true,
      isScrollControlled: true,
      builder: (sheet) => StatefulBuilder(
        builder: (context, refreshSheet) => SafeArea(
          child: SingleChildScrollView(
            child: Padding(
              padding: const EdgeInsets.only(bottom: 16),
              child: Column(
                mainAxisSize: MainAxisSize.min,
                children: [
                  Text('设置', style: Theme.of(context).textTheme.headlineSmall),
                  if (_ios == null)
                    SwitchListTile(
                      title: const Text('开机启动转发'),
                      value: _startOnBoot,
                      onChanged: (value) async {
                        await _perform(
                          () => _invoke<void>('setStartOnBoot', value),
                        );
                        if (context.mounted) refreshSheet(() {});
                      },
                    ),
                  SwitchListTile(
                    title: const Text('深色模式'),
                    value: _dark,
                    onChanged: (value) async {
                      await _perform(
                        () => _invoke<void>('setDarkTheme', value),
                      );
                      if (context.mounted) refreshSheet(() {});
                    },
                  ),
                  if (_ios == null)
                    ListTile(
                      leading: const Icon(Icons.battery_saver_outlined),
                      title: const Text('电池优化'),
                      subtitle: Text(
                        _batteryExempt ? '已允许后台运行' : '长时间锁屏可申请电池优化豁免',
                      ),
                      onTap: () {
                        Navigator.pop(sheet);
                        _perform(() => _invoke<void>('batterySettings'));
                      },
                    ),
                  ListTile(
                    leading: const Icon(Icons.file_open_outlined),
                    title: const Text('导入规则'),
                    enabled: !_running,
                    onTap: () {
                      Navigator.pop(sheet);
                      _import();
                    },
                  ),
                  ListTile(
                    leading: const Icon(Icons.save_alt_rounded),
                    title: const Text('导出规则'),
                    enabled: _rules.isNotEmpty,
                    onTap: () {
                      Navigator.pop(sheet);
                      _export();
                    },
                  ),
                  ListTile(
                    leading: const Icon(Icons.delete_sweep_outlined),
                    title: const Text('清空规则'),
                    enabled: !_running && _rules.isNotEmpty,
                    onTap: () {
                      Navigator.pop(sheet);
                      _delete(context);
                    },
                  ),
                ],
              ),
            ),
          ),
        ),
      ),
    );
  }
}

class _RuleEditor extends StatefulWidget {
  const _RuleEditor({this.rule});

  final Map<String, Object?>? rule;

  @override
  State<_RuleEditor> createState() => _RuleEditorState();
}

class _RuleEditorState extends State<_RuleEditor> {
  final _form = GlobalKey<FormState>();
  late final TextEditingController _name,
      _listenIp,
      _listenPort,
      _targetIp,
      _targetPort;
  late bool _tcp, _udp;
  bool _saving = false;
  String? _error;

  @override
  void initState() {
    super.initState();
    final rule = widget.rule;
    _name = TextEditingController(text: rule?['name'] as String?);
    final explicit = rule?['listenIp'] as String?;
    _listenIp = TextEditingController(
      text: explicit == null || explicit.isEmpty
          ? (rule?['resolvedIp'] as String?)
          : explicit,
    );
    _listenPort = TextEditingController(text: rule?['listenPort']?.toString());
    _targetIp = TextEditingController(text: rule?['targetIp'] as String?);
    _targetPort = TextEditingController(text: rule?['targetPort']?.toString());
    _tcp = rule?['tcp'] as bool? ?? true;
    _udp = rule?['udp'] as bool? ?? false;
  }

  @override
  void dispose() {
    for (final controller in [
      _name,
      _listenIp,
      _listenPort,
      _targetIp,
      _targetPort,
    ]) {
      controller.dispose();
    }
    super.dispose();
  }

  String? _validateIp(String? value) =>
      InternetAddress.tryParse(value?.trim() ?? '') == null
      ? '请输入有效的 IP 地址'
      : null;

  String? _validatePort(String? value, int from) {
    final port = int.tryParse(value?.trim() ?? '');
    return port == null || port < from || port > 65535
        ? '请输入 $from～65535'
        : null;
  }

  Future<void> _save() async {
    if (!_form.currentState!.validate()) return;
    if (!_tcp && !_udp) {
      setState(() => _error = '请至少选择一种转发协议。');
      return;
    }
    setState(() {
      _saving = true;
      _error = null;
    });
    try {
      await _invoke<void>('save', {
        'id': widget.rule?['id'],
        'name': _name.text.trim(),
        'listenIp': _listenIp.text.trim(),
        'listenPort': int.parse(_listenPort.text.trim()),
        'targetIp': _targetIp.text.trim(),
        'targetPort': int.parse(_targetPort.text.trim()),
        'tcp': _tcp,
        'udp': _udp,
        'enabled': widget.rule?['enabled'] as bool? ?? true,
      });
      if (mounted) Navigator.pop(context);
    } on PlatformException catch (error) {
      if (mounted)
        setState(() {
          _error = error.message ?? '保存失败，请重试。';
          _saving = false;
        });
    }
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(title: Text(widget.rule == null ? '新建规则' : '编辑规则')),
      body: SafeArea(
        child: Center(
          child: ConstrainedBox(
            constraints: const BoxConstraints(maxWidth: 640),
            child: Form(
              key: _form,
              child: ListView(
                padding: const EdgeInsets.all(20),
                children: [
                  _field(
                    _name,
                    '规则名称',
                    validator: (v) =>
                        v == null || v.trim().isEmpty ? '请输入名称' : null,
                  ),
                  const SizedBox(height: 18),
                  _field(
                    _listenIp,
                    '本机监听 IP',
                    helper: '例如 192.168.1.20。0.0.0.0 监听所有 IPv4 地址。',
                    validator: _validateIp,
                    address: true,
                  ),
                  _field(
                    _listenPort,
                    '本机监听端口',
                    validator: (v) => _validatePort(v, 1024),
                    number: true,
                  ),
                  const SizedBox(height: 18),
                  _field(
                    _targetIp,
                    '目标 IP',
                    validator: _validateIp,
                    address: true,
                  ),
                  _field(
                    _targetPort,
                    '目标端口',
                    validator: (v) => _validatePort(v, 1),
                    number: true,
                  ),
                  const SizedBox(height: 10),
                  Wrap(
                    spacing: 8,
                    children: [
                      FilterChip(
                        label: const Text('TCP'),
                        selected: _tcp,
                        onSelected: (v) => setState(() => _tcp = v),
                      ),
                      FilterChip(
                        label: const Text('UDP'),
                        selected: _udp,
                        onSelected: (v) => setState(() => _udp = v),
                      ),
                    ],
                  ),
                  if (_error != null)
                    Padding(
                      padding: const EdgeInsets.only(top: 8),
                      child: Text(
                        _error!,
                        style: TextStyle(
                          color: Theme.of(context).colorScheme.error,
                        ),
                      ),
                    ),
                  const SizedBox(height: 16),
                  FilledButton(
                    onPressed: _saving ? null : _save,
                    child: Text(_saving ? '正在保存…' : '保存规则'),
                  ),
                ],
              ),
            ),
          ),
        ),
      ),
    );
  }

  Widget _field(
    TextEditingController controller,
    String label, {
    String? helper,
    required String? Function(String?) validator,
    bool number = false,
    bool address = false,
  }) {
    return Padding(
      padding: const EdgeInsets.only(bottom: 10),
      child: TextFormField(
        controller: controller,
        decoration: InputDecoration(
          labelText: label,
          helperText: helper,
          helperMaxLines: 3,
          border: const OutlineInputBorder(),
        ),
        validator: validator,
        autocorrect: !address,
        enableSuggestions: !address,
        textInputAction: TextInputAction.next,
        keyboardType: number ? TextInputType.number : TextInputType.text,
        inputFormatters: number
            ? [FilteringTextInputFormatter.digitsOnly]
            : null,
      ),
    );
  }
}
