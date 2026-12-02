# TNeKo for Android

[![API](https://img.shields.io/badge/API-21%2B-brightgreen.svg?style=flat)](https://android-arsenal.com/api?level=21)
[![Releases](https://img.shields.io/github/v/release/tikkacn/TNeKo)](https://github.com/tikkacn/TNeKo/releases)
[![License: GPL-3.0](https://img.shields.io/badge/license-GPL--3.0-orange.svg)](https://www.gnu.org/licenses/gpl-3.0)

sing-box / universal proxy client for Android (`net.uutec.tneko`).

一款基于 sing-box 的 Android 通用代理客户端（包名：`net.uutec.tneko`）。

## 下载 / Downloads

- [GitHub Releases](https://github.com/tikkacn/TNeKo/releases)

## 文档与使用指南 / Documentation & Guide

- https://guide.uutec.net

## 支持的代理协议 / Supported Proxy Protocols

* SOCKS (4/4a/5)
* HTTP(S)
* SSH
* Shadowsocks
* VMess
* Trojan
* VLESS
* AnyTLS
* ShadowTLS
* TUIC
* Hysteria 1/2
* WireGuard
* Trojan-Go (trojan-go-plugin)
* NaïveProxy (naive-plugin)
* Mieru (mieru-plugin)

插件下载与使用说明请访问 [使用指南](https://guide.uutec.net)。

For plugin downloads and setup instructions, please visit [the guide](https://guide.uutec.net).

## 支持的订阅格式 / Supported Subscription Formats

* 常见订阅格式（Shadowsocks、ClashMeta、v2rayN 等）
* sing-box 出站配置
* 默认订阅 User-Agent：`TNeKo/Android/<version> (Prefer ClashMeta Format)`

仅支持解析出站节点，分流规则等信息会被忽略。

* Widely used formats (Shadowsocks, ClashMeta, v2rayN, etc.)
* sing-box outbound configuration
* Default subscription User-Agent: `TNeKo/Android/<version> (Prefer ClashMeta Format)`

Only outbound nodes are parsed; routing rules and related fields are ignored.

## 自动构建与签名发布 / CI & Signed Release

GitHub Actions 工作流（`.github/workflows/release.yml`）支持推送 `v*` 标签自动发布或手动触发，需在仓库 Secrets 中配置以下签名凭据：

- `SIGNING_KEYSTORE_B64`：Base64 编码的签名 Keystore 文件
- `SIGNING_KEYSTORE_PASSWORD`：Keystore 密码
- `SIGNING_KEY_ALIAS`：签名密钥别名
- `SIGNING_KEY_PASSWORD`：签名密钥密码

## 许可证 / License

本项目基于 [GNU General Public License v3.0 (GPL-3.0)](LICENSE) 开源发布。

This project is licensed under the [GNU General Public License v3.0 (GPL-3.0)](LICENSE).

## 致谢 / Credits

Upstream & Android GUI:

- [MatsuriDayo/NekoBoxForAndroid](https://github.com/MatsuriDayo/NekoBoxForAndroid) (v1.4.2)
- [SagerNet/SagerNet](https://github.com/SagerNet/SagerNet)
- [shadowsocks/shadowsocks-android](https://github.com/shadowsocks/shadowsocks-android)

Core:

- [SagerNet/sing-box](https://github.com/SagerNet/sing-box)
- [MatsuriDayo/sing-box](https://github.com/MatsuriDayo/sing-box)
- [MatsuriDayo/libneko](https://github.com/MatsuriDayo/libneko)

Web Dashboard:

- [MetaCubeX/Yacd-meta](https://github.com/MetaCubeX/Yacd-meta)
