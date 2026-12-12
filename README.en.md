# Fwd · Android Port Forwarding

[简体中文](README.md) · **English**

Fwd (PortForwardApp) listens on a selected port on your Android phone or tablet and forwards incoming traffic to another device's IP address and port. With an Android hotspot or tethered connection, you can give other devices access to a reachable web service, development server, or game server.

For example, forward TCP port `8080` on the phone's hotspot interface to `192.168.1.50:80`. A device connected to the hotspot can reach the web service through the phone's hotspot IP on port `8080`.

## Features

- **TCP and UDP forwarding** on the same rule or on separate rules.
- **Manual listener addresses** with a local IP and port and a destination IP and port. Use `0.0.0.0` to listen on all local IPv4 addresses.
- **Rule management** for creating, editing, enabling, disabling and deleting rules, with an option to clear all rules.
- **Background forwarding and recovery** through an Android foreground service, with a persistent notification and a Stop action.
- **Optional start on boot** and **JSON import and export** for rule backups and sharing.

## Quick start

1. Create a rule and enter the listener IP, port, protocol, and destination IP and port. Make sure the Android device can reach the destination.
2. Enable the rule and tap **开始转发** (Start forwarding). Once the notification appears, connect to the Android device at the listener IP and port. If the rule uses `0.0.0.0`, connect to an actual reachable IP of the device.
3. Tap **停止转发** (Stop forwarding) in the app or notification.

Android's deep idle mode can restrict background network access. For extended screen-off forwarding, use **设置 → 电池优化** (Settings → Battery optimization) to request an exemption. Public internet access also depends on upstream routing, firewalls and your carrier.

## Download and build

**Android 10 (API 29) or later** supports signed APK builds and background forwarding. **iOS 14 or later** has an unsigned IPA that requires signing before installation. Allow Local Network access and keep the iOS app in the foreground while forwarding. Locking the screen or switching apps stops forwarding. [GitHub Releases](https://github.com/bluarry/PortForwardApp/releases)

Use Flutter 3.35.7, JDK 24.0.2+12 and Android SDK 35. Native Java source is compiled to Java 17 bytecode.

```sh
flutter pub get
flutter test
flutter build apk --debug
bash android/gradlew -p android :app:testDebugUnitTest
```

## Project origins and acknowledgments

PortForwardApp is based on Fwd, an Android port forwarding app developed by Elixsr. Thanks to Elixsr and all upstream contributors for building and open-sourcing the app. [Upstream FwdPortForwardingApp repository](https://github.com/elixsr/FwdPortForwardingApp)

## License

This project is licensed under the [GNU GPL v3](LICENSE.txt).
