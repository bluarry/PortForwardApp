# Fwd · Android 端口转发

**简体中文** · [English](README.en.md)

Fwd（PortForwardApp）可以在 Android 手机或平板上监听指定端口，并将收到的网络流量转发到另一台设备的 IP 地址和端口。当手机开启热点或网络共享时，可以用它让其他设备访问手机能连通的 Web 服务、开发环境或游戏服务器。

例如，手机在热点接口上监听 TCP 端口 `8080`，并把流量转发到 `192.168.1.50:80`。连上热点的设备访问「手机热点 IP + 端口 8080」，就能访问该 Web 服务。

## 主要功能

| 功能 | 说明 |
| --- | --- |
| TCP 和 UDP 转发 | 每条规则可选择 TCP、UDP，或同时启用两种协议。 |
| 指定监听接口 | 选择 Android 设备上的网络接口和监听端口，并设置目标 IP 和端口。 |
| 管理转发规则 | 新建、编辑、启用或停用规则，支持删除和批量清空。 |
| 后台转发与恢复 | 由 Android 前台服务持续转发，支持切换应用和锁屏场景。服务意外退出后会尝试恢复，可从常驻通知停止转发。 |
| 开机自动运行 | 在设置中开启后，设备开机时会自动启动转发。 |
| 导入和导出 | 通过 JSON 文件备份、迁移或分享转发规则。 |

## 快速开始

1. 新建规则，选择监听接口、协议和端口，再填写目标 IP 和端口。确保 Android 设备能访问目标地址。
2. 启用规则并点击 **Start**。看到转发通知后，从另一台设备访问 Android 设备在所选接口上的 IP 和监听端口。
3. 使用结束后，在 App 或通知中点击 **Stop**。

Android 深度休眠可能限制后台网络。需要长时间锁屏运行时，可在 **设置 → Battery optimization** 为 Fwd 申请电池优化豁免。公网访问还取决于上游路由、防火墙和运营商网络。

## 下载与兼容性

本仓库的构建支持 **Android 10（API 29）及以上**。发布版本可在 [GitHub Releases](https://github.com/bluarry/PortForwardApp/releases) 查看，调试 APK 可在成功的 [Android CI](https://github.com/bluarry/PortForwardApp/actions/workflows/ci.yml) 运行中下载。

## 构建与发布

使用 JDK 24.0.2+12 和 Android SDK 35。Gradle 将 Java 源码编译为 Java 17 字节码。

```sh
bash ./gradlew :app:testDebugUnitTest :app:assembleDebug
```

推送到 `master` 或提交面向 `master` 的拉取请求时，GitHub Actions 会运行单元测试并构建调试 APK。推送 `v1.5.3` 这类标签会构建、签名并发布 APK 和 SHA-256 校验文件，`v1.5.3-rc.1` 这类标签会发布为预发布版。

| GitHub Actions Secret | 用途 |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | 发布密钥库的 Base64 编码 |
| `ANDROID_SIGNING_STORE_PASSWORD` | 密钥库密码 |
| `ANDROID_SIGNING_KEY_ALIAS` | 发布密钥别名 |
| `ANDROID_SIGNING_KEY_PASSWORD` | 发布密钥密码 |

发布前更新 `app/version.properties`。需要覆盖安装时，使用与已安装版本相同的签名密钥。

Fwd 源自 Elixsr 的开源项目，按 [GNU GPL v3](LICENSE.txt) 授权。
