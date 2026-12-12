# Fwd · Android 端口转发

**简体中文** · [English](README.en.md)

Fwd（PortForwardApp）可以在 Android 手机或平板上监听指定端口，并将收到的网络流量转发到另一台设备的 IP 地址和端口。当手机开启热点或网络共享时，可以用它让其他设备访问手机能连通的 Web 服务、开发环境或游戏服务器。

例如，在「本机监听 IP」填入手机的热点 IP，监听 TCP 端口 `8080`，并把流量转发到 `192.168.1.50:80`。连上热点的设备访问「手机热点 IP + 端口 8080」，就能访问该 Web 服务。

## 主要功能

| 功能 | 说明 |
| --- | --- |
| TCP 和 UDP 转发 | 每条规则可选择 TCP、UDP，或同时启用两种协议。 |
| 手动指定监听地址 | 输入本机监听 IP 和端口，并设置目标 IP 和端口。填 `0.0.0.0` 可监听本机所有 IPv4 地址。 |
| 管理转发规则 | 新建、编辑、启用或停用规则，支持删除和批量清空。 |
| 后台转发与恢复 | 由 Android 前台服务持续转发，支持切换应用和锁屏场景。服务意外退出后会尝试恢复，可从常驻通知停止转发。 |
| 开机自动运行 | 在设置中开启后，设备开机时会自动启动转发。 |
| 导入和导出 | 通过 JSON 文件备份、迁移或分享转发规则。 |

## 快速开始

1. 新建规则，输入本机监听 IP 和端口，选择 TCP 或 UDP，再填写目标 IP 和端口。确保 Android 设备能访问目标地址。
2. 启用规则并点击「开始转发」。看到转发通知后，从另一台设备访问本机监听 IP 和端口。如果填写的是 `0.0.0.0`，连接时使用 Android 设备实际可达的 IP。
3. 使用结束后，在 App 或通知中点击「停止转发」。

Android 深度休眠可能限制后台网络。需要长时间锁屏运行时，可在「设置 → 电池优化」为端口转发应用申请电池优化豁免。公网访问还取决于上游路由、防火墙和运营商网络。

## 下载与兼容性

- **Android 10（API 29）及以上**支持签名 APK 和后台转发。调试 APK 可在成功的 [CI 运行](https://github.com/bluarry/PortForwardApp/actions/workflows/ci.yml) 中下载。
- **iOS 14 及以上**提供未签名 IPA，需要自行签名后安装。首次使用时允许「本地网络」权限。请保持应用在前台，切出应用或锁屏会停止转发。

两个平台的发布文件和 SHA-256 校验值均可在 [GitHub Releases](https://github.com/bluarry/PortForwardApp/releases) 查看。

## 项目来源与致谢

PortForwardApp 基于 Elixsr 开发的 Android 端口转发应用 Fwd。感谢 Elixsr 和原项目的所有贡献者开发并开源这款应用。[上游项目 FwdPortForwardingApp](https://github.com/elixsr/FwdPortForwardingApp)

## 开源许可证

本项目按 [GNU GPL v3](LICENSE.txt) 授权。
