# Fwd: the port forwarding app

## Building and releasing

Use JDK 24.0.2+12 and Android SDK 35. Gradle compiles Java sources to Java 17 bytecode.

```sh
bash ./gradlew :app:testDebugUnitTest :app:assembleDebug
```

GitHub Actions runs the unit tests and builds a debug APK on pushes to `master` and pull requests. A version tag such as `v1.5.2` builds, signs and publishes a release APK and its SHA-256 checksum. Tags with a suffix such as `v1.5.2-rc.1` publish a prerelease.

Set these GitHub Actions repository secrets before tagging a release.

| Secret | Value |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | Base64 encoding of the release keystore |
| `ANDROID_KEYSTORE_PASSWORD` | Keystore password |
| `ANDROID_KEY_ALIAS` | Release key alias |
| `ANDROID_KEY_PASSWORD` | Release key password |

Use the original release signing key for upgrades of existing installations. Update `app/version.properties` before tagging a new release.

![Fwd icon](app/src/main/res/mipmap-xxxhdpi/ic_launcher.png)

*Fwd: the port forwarding app* allows you to use your Android device's network interfaces to forward ports over a tethered connection, perfect for hosting servers or opening your NAT type for gaming. Fwd is  designed to facilitate easy and accessible port forwarding from your Android device. 

It is a must have for network enthusiasts and professionals who are interested in port forwarding. When using your phone as a hotspot (tethering), this app allows you to use your Android device as a gateway to a webserver, media server or game server (just to name a few).

## Features

* __Rules__ 

    Create and remove port forwarding rules.
    
* __Protocols__

    Port forward through TCP, UDP or both at the same time.
    
* __Flexible__ 

    Forward from every available network adapter on your device.
    
* __User Friendly__ 

    Easily remove all existing rules and start again.
    
* __Support__ 

     Get help through a fully featured support page.


## Extra Information
Get a quick rundown of the app on the [Fwd website](http://elix.sr/fwd)

## Download
[Get Fwd on the Google Play Store here!](https://play.google.com/store/apps/details?id=com.elixsr.portforwarder)

## Donate
Fwd: the port forwarding app is completely **free** and **open source**. If you find the app useful please consider donating to help support continued development. Your donation will help us improve the app and continue support :) 

**To support development, please [donate here](http://elix.sr/fwd/donate/donate.html)**

## Feedback and Support
As always, comments and criticism are more than encouraged, we love hearing everyone’s feedback! And should you need any help, feel free to visit our [support site](http://support.elix.sr/#!/products/fwd) or contact us at contact@elix.sr 
