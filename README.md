# TNeKo for Android

[![API](https://img.shields.io/badge/API-21%2B-brightgreen.svg?style=flat)](https://android-arsenal.com/api?level=21)
[![Releases](https://img.shields.io/github/v/release/tikkacn/TNeKo)](https://github.com/tikkacn/TNeKo/releases)
[![License: GPL-3.0](https://img.shields.io/badge/license-GPL--3.0-orange.svg)](https://www.gnu.org/licenses/gpl-3.0)

sing-box + built-in Xray-core & Mieru v3 universal proxy client for Android (`net.uutec.tneko`).

一款基于 sing-box 并内置 Xray-core 与 Mieru v3 引擎的 Android 通用代理客户端（包名：`net.uutec.tneko`）。

## 下载 / Downloads

- [GitHub Releases](https://github.com/tikkacn/TNeKo/releases)

## 文档与使用指南 / Documentation & Guide

- https://guide.uutec.net

## 核心增强特性 / Key Highlights

- **VLESS XHTTP（SplitHTTP）与 VLESS Encryption 开箱即用**：内置 `Xray-core` 引擎，自动识别 `vless://...?type=xhttp` 与 ClashMeta/Mihomo `xhttp-opts`，支持 `auto` / `packet-up` / `stream-up` / `stream-one`、`xmux`、上下行分离 `downloadSettings`；单进程多节点复用，不启用 XHTTP 时零额外进程与内存占用。
- **Mieru v3 免插件开箱即用**：内置 `enfein/mieru v3` 引擎（原生 Android VPN `protect_path` 保护），完整支持 `port-range` 端口范围、`multiplexing` 多路复用等级、`handshake-mode`、域名直填、ClashMeta `type: mieru` 订阅与 `mierus://` 分享链接。
- **内置常用分流规则集与一键模式切换**：预打包 18 套精选 sing-box 二进制 `.srs` 规则集（含广告拦截、AI 服务、GFW 黑名单、blackmatrix7 海外常用代理、Telegram、YouTube/Netflix/Disney+/TikTok、Apple/Microsoft/Google 中国直连、国内域名与 IP 等），支持一键切换「绕过中国大陆（白名单） / 黑名单模式 / 全局代理」以及规则集快速添加。
- **规则集与 GeoIP/GeoSite 后台自动更新**：内置 WorkManager 定时更新（默认每 24 小时），支持原子替换与魔数校验，下载异常自动保留旧版文件。

## 支持的代理协议 / Supported Proxy Protocols

* SOCKS (4/4a/5)
* HTTP(S)
* SSH
* Shadowsocks
* VMess
* Trojan
* VLESS (TCP / WS / gRPC / HTTPUpgrade / **XHTTP** / Reality / Vision / Encryption)
* AnyTLS
* ShadowTLS
* TUIC
* Hysteria 1/2
* WireGuard
* **Mieru v3 (built-in, no external plugin needed)**
* Trojan-Go (trojan-go-plugin)
* NaïveProxy (naive-plugin)

更多插件与使用说明请访问 [使用指南](https://guide.uutec.net)。

For additional plugins and setup instructions, please visit [the guide](https://guide.uutec.net).

## 支持的订阅格式 / Supported Subscription Formats

* 常见订阅格式（Shadowsocks、ClashMeta/Mihomo、v2rayN、`vless://` XHTTP、`mierus://` 等）
* sing-box 出站配置
* 默认订阅 User-Agent：`TNeKo/Android/<version> (Prefer ClashMeta Format)`

## 自动构建与签名发布 / CI & Signed Release

GitHub Actions 工作流（`.github/workflows/release.yml`）支持推送 `v*` 标签自动发布或手动触发，会自动交叉编译 `libcore.aar`、内置 `libxray.so` 与 `libmieru.so`，并打包最新离线 `geoip.db` / `geosite.db` / `.srs` 规则集。需在仓库 Secrets 中配置以下签名凭据：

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

Core & Built-in Engines:

- [SagerNet/sing-box](https://github.com/SagerNet/sing-box)
- [MatsuriDayo/sing-box](https://github.com/MatsuriDayo/sing-box)
- [MatsuriDayo/libneko](https://github.com/MatsuriDayo/libneko)
- [XTLS/Xray-core](https://github.com/XTLS/Xray-core)
- [enfein/mieru](https://github.com/enfein/mieru)

Rule Sets:

- [DustinWin/ruleset_geodata](https://github.com/DustinWin/ruleset_geodata)
- [blackmatrix7/ios_rule_script](https://github.com/blackmatrix7/ios_rule_script)
- [SagerNet/sing-geoip](https://github.com/SagerNet/sing-geoip) / [SagerNet/sing-geosite](https://github.com/SagerNet/sing-geosite)

Web Dashboard:

- [MetaCubeX/Yacd-meta](https://github.com/MetaCubeX/Yacd-meta)
