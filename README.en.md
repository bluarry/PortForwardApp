# Fwd · Android Port Forwarding

[简体中文](README.md) · **English**

Fwd (PortForwardApp) listens on a selected port on your Android phone or tablet and forwards incoming traffic to another device's IP address and port. With an Android hotspot or tethered connection, you can give other devices access to a reachable web service, development server, or game server.

For example, forward TCP port `8080` on the phone's hotspot interface to `192.168.1.50:80`. A device connected to the hotspot can reach the web service through the phone's hotspot IP on port `8080`.

## Features

- **TCP and UDP forwarding** on the same rule or on separate rules.
- **Configurable listeners** with a network interface, local port, destination IP and destination port.
- **Rule management** for creating, editing, enabling, disabling and deleting rules, with an option to clear all rules.
- **Background forwarding and recovery** through an Android foreground service, with a persistent notification and a Stop action.
- **Optional start on boot** and **JSON import and export** for rule backups and sharing.

## Quick start

1. Create a rule and select the listening interface, protocol and port. Enter the destination IP and port. Make sure the Android device can reach the destination.
2. Enable the rule and tap **Start**. Once the forwarding notification appears, connect to the Android device's IP on the selected interface and port.
3. Tap **Stop** in the app or notification to stop forwarding.

Android's deep idle mode can restrict background network access. For extended screen-off forwarding, use **Settings → Battery optimization** to request an exemption. Public internet access also depends on upstream routing, firewalls and your carrier.

## Download and build

This repository's builds require **Android 10 (API 29) or later**. See [GitHub Releases](https://github.com/bluarry/PortForwardApp/releases) for published versions or a successful [Android CI run](https://github.com/bluarry/PortForwardApp/actions/workflows/ci.yml) for a debug APK.

Use JDK 24.0.2+12 and Android SDK 35. Java source is compiled to Java 17 bytecode.

```sh
bash ./gradlew :app:testDebugUnitTest :app:assembleDebug
```

See the [build and release instructions](README.md#构建与发布) for tag conventions and release signing.

Fwd originated as an open-source app by Elixsr and is licensed under the [GNU GPL v3](LICENSE.txt).
