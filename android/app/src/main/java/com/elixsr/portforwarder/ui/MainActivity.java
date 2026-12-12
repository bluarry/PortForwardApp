/*
 * Fwd: the port forwarding app
 * Copyright (C) 2016 Elixsr Ltd
 * Licensed under the GNU General Public License, version 3 or later.
 */
package com.elixsr.portforwarder.ui;

import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.net.InetAddresses;
import android.net.Uri;
import android.os.PowerManager;
import android.preference.PreferenceManager;
import android.provider.Settings;
import android.util.Log;

import androidx.localbroadcastmanager.content.LocalBroadcastManager;

import com.elixsr.portforwarder.dao.RuleDao;
import com.elixsr.portforwarder.db.RuleDbHelper;
import com.elixsr.portforwarder.forwarding.ForwardingManager;
import com.elixsr.portforwarder.forwarding.ForwardingService;
import com.elixsr.portforwarder.models.RuleModel;
import com.elixsr.portforwarder.util.RuleHelper;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.flutter.embedding.android.FlutterActivity;
import io.flutter.embedding.engine.FlutterEngine;
import io.flutter.plugin.common.MethodCall;
import io.flutter.plugin.common.MethodChannel;

public class MainActivity extends FlutterActivity {
    private static final int DOCUMENT_IMPORT = 100;
    private static final int DOCUMENT_EXPORT = 101;
    private static final String PREF_START_ON_BOOT = "pref_start_on_boot";
    private static final String PREF_DARK_THEME = "pref_dark_theme";

    private MethodChannel channel;
    private MethodChannel.Result documentResult;
    private String exportContents;

    private final BroadcastReceiver forwardingUpdates = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (channel == null) return;
            String message = intent.getStringExtra(ForwardingService.PORT_FORWARD_SERVICE_ERROR_MESSAGE);
            if (message != null) {
                channel.invokeMethod("forwardingError", message);
            } else {
                channel.invokeMethod("forwardingChanged", isActive());
            }
        }
    };

    @Override
    public void configureFlutterEngine(FlutterEngine engine) {
        super.configureFlutterEngine(engine);
        channel = new MethodChannel(engine.getDartExecutor().getBinaryMessenger(), "port_forward/android");
        channel.setMethodCallHandler(this::handleCall);
        LocalBroadcastManager.getInstance(this).registerReceiver(forwardingUpdates,
                new IntentFilter(ForwardingService.BROADCAST_ACTION));
    }

    @Override
    public void cleanUpFlutterEngine(FlutterEngine engine) {
        LocalBroadcastManager.getInstance(this).unregisterReceiver(forwardingUpdates);
        channel.setMethodCallHandler(null);
        channel = null;
        super.cleanUpFlutterEngine(engine);
    }

    private boolean isActive() {
        return ForwardingService.isForwardingRequested(this) || ForwardingManager.getInstance().isEnabled();
    }

    private void handleCall(MethodCall call, MethodChannel.Result result) {
        try {
            if ("pickImport".equals(call.method) || "pickExport".equals(call.method)) {
                openDocumentPicker(call, result);
                return;
            }
            Object value;
            try (RuleDbHelper database = new RuleDbHelper(this)) {
                value = runCommand(call, new RuleDao(database));
            }
            result.success(value);
        } catch (IllegalArgumentException e) {
            result.error("invalid", e.getMessage(), null);
        } catch (ActivityNotFoundException e) {
            result.error("unavailable", "设备没有可用的系统页面或文件选择器。", null);
        } catch (RuntimeException e) {
            Log.e("PortForwardApp", "Command failed: " + call.method, e);
            result.error("operation_failed", "操作失败，请重试。", null);
        }
    }

    private Object runCommand(MethodCall call, RuleDao dao) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);
        switch (call.method) {
            case "snapshot":
                List<Map<String, Object>> rules = new ArrayList<>();
                for (RuleModel rule : dao.getAllRuleModels()) rules.add(ruleToMap(rule));
                Map<String, Object> snapshot = new HashMap<>();
                snapshot.put("rules", rules);
                snapshot.put("running", isActive());
                snapshot.put("startOnBoot", prefs.getBoolean(PREF_START_ON_BOOT, false));
                snapshot.put("darkTheme", prefs.getBoolean(PREF_DARK_THEME, false));
                snapshot.put("batteryExempt", isBatteryExempt());
                return snapshot;
            case "start":
                if (dao.getAllEnabledRuleModels().isEmpty()) {
                    throw new IllegalArgumentException("请先启用至少一条规则。");
                }
                if (!isActive()) ForwardingService.startForwarding(this);
                return true;
            case "stop":
                ForwardingService.stopForwarding(this);
                return false;
            case "save":
                requireStopped();
                RuleModel rule = ruleFromMap(call.arguments(), false);
                Number id = call.argument("id");
                if (id == null) {
                    dao.insertRule(rule);
                } else {
                    rule.setId(id.longValue());
                    dao.updateRule(rule);
                }
                return null;
            case "enable":
                requireStopped();
                dao.setEnabled(((Number) call.argument("id")).longValue(), Boolean.TRUE.equals(call.argument("enabled")));
                return null;
            case "delete":
                requireStopped();
                dao.deleteRule(((Number) call.arguments).longValue());
                return null;
            case "clear":
                requireStopped();
                dao.deleteAllRules();
                return null;
            case "importRules":
                requireStopped();
                List<RuleModel> imported = new ArrayList<>();
                for (Map<?, ?> item : call.<List<Map<?, ?>>>arguments()) imported.add(ruleFromMap(item, true));
                dao.insertRules(imported);
                return imported.size();
            case "setStartOnBoot":
                prefs.edit().putBoolean(PREF_START_ON_BOOT, Boolean.TRUE.equals(call.arguments)).apply();
                return null;
            case "setDarkTheme":
                prefs.edit().putBoolean(PREF_DARK_THEME, Boolean.TRUE.equals(call.arguments)).apply();
                return null;
            case "batterySettings":
                openBatterySettings();
                return null;
            default:
                throw new IllegalArgumentException("不支持的操作。");
        }
    }

    private void requireStopped() {
        if (isActive()) throw new IllegalArgumentException("请先停止转发，再修改规则。");
    }

    private static RuleModel ruleFromMap(Map<?, ?> data, boolean importing) {
        String name = string(data.get("name"));
        String listenIp = string(data.get("listenIp"));
        String legacyInterface = importing ? string(data.get("legacyInterface")) : "";
        String targetIp = string(data.get("targetIp"));
        boolean tcp = Boolean.TRUE.equals(data.get("tcp"));
        boolean udp = Boolean.TRUE.equals(data.get("udp"));
        if (name.isEmpty() || (!tcp && !udp)) {
            throw new IllegalArgumentException("请填写规则名称并选择协议。");
        }
        if (!listenIp.isEmpty()) parseIp(listenIp, "监听 IP 格式不正确。");
        if (listenIp.isEmpty() && !importing) {
            throw new IllegalArgumentException("请填写监听 IP。");
        }
        int listenPort = port(data.get("listenPort"), RuleHelper.MIN_PORT_VALUE, "监听端口须在 1024～65535 之间。");
        int targetPort = port(data.get("targetPort"), RuleHelper.TARGET_MIN_PORT, "目标端口须在 1～65535 之间。");
        RuleModel rule = new RuleModel(tcp, udp, name, legacyInterface, listenPort,
                new InetSocketAddress(parseIp(targetIp, "目标 IP 格式不正确。"), targetPort));
        rule.setListenIp(listenIp);
        rule.setEnabled(Boolean.TRUE.equals(data.get("enabled")) && (!listenIp.isEmpty() || !legacyInterface.isEmpty()));
        return rule;
    }

    private static java.net.InetAddress parseIp(String address, String error) {
        try {
            return InetAddresses.parseNumericAddress(address);
        } catch (IllegalArgumentException ignored) {
            throw new IllegalArgumentException(error);
        }
    }

    private static int port(Object value, int min, String error) {
        if (!(value instanceof Integer) && !(value instanceof Long)) throw new IllegalArgumentException(error);
        long number = ((Number) value).longValue();
        if (number < min || number > 65535) throw new IllegalArgumentException(error);
        return (int) number;
    }

    private static String string(Object value) {
        return value instanceof String ? ((String) value).trim() : "";
    }

    private static Map<String, Object> ruleToMap(RuleModel rule) {
        Map<String, Object> data = new HashMap<>();
        data.put("id", rule.getId());
        data.put("name", rule.getName());
        data.put("listenIp", string(rule.getListenIp()));
        data.put("legacyInterface", string(rule.getFromInterfaceName()));
        data.put("listenPort", rule.getFromPort());
        data.put("targetIp", rule.getTarget().getHostString());
        data.put("targetPort", rule.getTargetPort());
        data.put("tcp", rule.isTcp());
        data.put("udp", rule.isUdp());
        data.put("enabled", rule.isEnabled());
        if (string(rule.getListenIp()).isEmpty() && !string(rule.getFromInterfaceName()).isEmpty()) {
            try {
                data.put("resolvedIp", rule.resolveListener().getAddress().getHostAddress());
            } catch (SocketException | IllegalArgumentException ignored) {
                // The saved interface may not be connected. Let the user enter an address.
            }
        }
        return data;
    }

    private boolean isBatteryExempt() {
        return getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName());
    }

    private void openBatterySettings() {
        if (!isBatteryExempt()) {
            try {
                startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.fromParts("package", getPackageName(), null)));
                return;
            } catch (ActivityNotFoundException | SecurityException ignored) {
                // Fall back to the system's list on devices without a direct prompt.
            }
        }
        startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
    }

    private void openDocumentPicker(MethodCall call, MethodChannel.Result result) {
        if (documentResult != null) throw new IllegalArgumentException("请先关闭文件选择器。");
        boolean exporting = "pickExport".equals(call.method);
        Intent picker = new Intent(exporting ? Intent.ACTION_CREATE_DOCUMENT : Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType(exporting ? "application/json" : "*/*");
        if (exporting) picker.putExtra(Intent.EXTRA_TITLE, "端口转发规则.json");
        startActivityForResult(picker, exporting ? DOCUMENT_EXPORT : DOCUMENT_IMPORT);
        documentResult = result;
        exportContents = exporting ? call.arguments() : null;
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if ((requestCode != DOCUMENT_EXPORT && requestCode != DOCUMENT_IMPORT) || documentResult == null) return;
        try {
            if (resultCode != RESULT_OK || data == null || data.getData() == null) {
                documentResult.success(null);
            } else if (requestCode == DOCUMENT_EXPORT) {
                try (OutputStream output = getContentResolver().openOutputStream(data.getData(), "wt")) {
                    if (output == null) throw new IOException("No output stream");
                    output.write(exportContents.getBytes(StandardCharsets.UTF_8));
                }
                documentResult.success(true);
            } else {
                documentResult.success(readDocument(data.getData()));
            }
        } catch (IOException | SecurityException e) {
            documentResult.error("file_error", "无法读写规则文件，请确认文件可访问且小于 1 MB。", null);
        } finally {
            documentResult = null;
            exportContents = null;
        }
    }

    private String readDocument(Uri uri) throws IOException {
        try (InputStream input = getContentResolver().openInputStream(uri);
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            if (input == null) throw new IOException("No input stream");
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) {
                if (output.size() + count > 1024 * 1024) throw new IOException("Document too large");
                output.write(buffer, 0, count);
            }
            return new String(output.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}
