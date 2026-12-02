package io.nekohasekai.sagernet.fmt.v2ray

import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.fmt.LOCALHOST
import io.nekohasekai.sagernet.fmt.trojan.TrojanBean
import io.nekohasekai.sagernet.ktx.isIpAddress
import io.nekohasekai.sagernet.ktx.toStringPretty
import moe.matsuri.nb4a.utils.listByLineOrComma
import org.json.JSONArray
import org.json.JSONObject

data class XrayOutboundEntry(
    val localPort: Int,
    val bean: StandardV2RayBean,
    val downloadMappedEndpoint: Pair<String, Int>? = null,
)

/**
 * Inspects xhttp extra JSON for split uplink/downlink downloadSettings target (address, port).
 */
fun extractXhttpDownloadTarget(extraJson: String?): Pair<String, Int>? {
    if (extraJson.isNullOrBlank()) return null
    return try {
        val extra = JSONObject(extraJson)
        val dl = extra.optJSONObject("downloadSettings") ?: return null
        val address = dl.optString("address", "").trim()
        val port = dl.optInt("port", 0)
        if (address.isNotBlank() && port in 1..65535) {
            address to port
        } else {
            null
        }
    } catch (_: Exception) {
        null
    }
}

/**
 * Builds a single consolidated Xray-core JSON configuration hosting 1 or N outbounds
 * (prevents spawning multiple Xray processes in selector/chain modes).
 */
fun buildXrayConfig(
    entries: List<XrayOutboundEntry>,
    logLevel: Int = DataStore.logLevel,
): String {
    val inbounds = JSONArray()
    val outbounds = JSONArray()
    val rules = JSONArray()

    for (entry in entries) {
        val inTag = "in-${entry.localPort}"
        val outTag = "out-${entry.localPort}"

        inbounds.put(JSONObject().apply {
            put("tag", inTag)
            put("listen", LOCALHOST)
            put("port", entry.localPort)
            put("protocol", "socks")
            put("settings", JSONObject().apply {
                put("auth", "noauth")
                put("udp", true)
                put("ip", LOCALHOST)
            })
        })

        outbounds.put(buildXrayOutbound(outTag, entry.bean, entry.downloadMappedEndpoint))

        rules.put(JSONObject().apply {
            put("type", "field")
            put("inboundTag", JSONArray().put(inTag))
            put("outboundTag", outTag)
        })
    }

    return JSONObject().apply {
        put("log", JSONObject().apply {
            put(
                "loglevel", when (logLevel) {
                    0 -> "none"
                    1 -> "warning"
                    2 -> "info"
                    3, 4 -> "debug"
                    else -> "warning"
                }
            )
        })
        put("inbounds", inbounds)
        put("outbounds", outbounds)
        put("routing", JSONObject().apply {
            put("domainStrategy", "AsIs")
            put("rules", rules)
        })
    }.toStringPretty()
}

private fun buildXrayOutbound(
    tag: String,
    bean: StandardV2RayBean,
    downloadMappedEndpoint: Pair<String, Int>?,
): JSONObject {
    val addr = bean.finalAddress.takeIf { !it.isNullOrBlank() } ?: bean.serverAddress
    val port = if (bean.finalPort > 0) bean.finalPort else bean.serverPort
    val isXhttp = "xhttp".equals(bean.type, ignoreCase = true)

    val outbound = JSONObject()
    outbound.put("tag", tag)

    when (bean) {
        is VMessBean -> {
            if (bean.isVLESS) {
                outbound.put("protocol", "vless")
                outbound.put("settings", JSONObject().apply {
                    put("vnext", JSONArray().put(JSONObject().apply {
                        put("address", addr)
                        put("port", port)
                        put("users", JSONArray().put(JSONObject().apply {
                            put("id", bean.uuid)
                            val vlessEnc = bean.vlessEncryption?.trim().orEmpty()
                            put("encryption", if (vlessEnc.isNotBlank()) vlessEnc else "none")
                            // XHTTP forbids XTLS-Vision flow
                            if (!isXhttp && bean.encryption.isNotBlank() && bean.encryption != "auto") {
                                put("flow", bean.encryption)
                            }
                        }))
                    }))
                })
            } else {
                outbound.put("protocol", "vmess")
                outbound.put("settings", JSONObject().apply {
                    put("vnext", JSONArray().put(JSONObject().apply {
                        put("address", addr)
                        put("port", port)
                        put("users", JSONArray().put(JSONObject().apply {
                            put("id", bean.uuid)
                            put("alterId", bean.alterId ?: 0)
                            put("security", bean.encryption.takeIf { it.isNotBlank() } ?: "auto")
                        }))
                    }))
                })
            }
        }

        is TrojanBean -> {
            outbound.put("protocol", "trojan")
            outbound.put("settings", JSONObject().apply {
                put("servers", JSONArray().put(JSONObject().apply {
                    put("address", addr)
                    put("port", port)
                    put("password", bean.password)
                }))
            })
        }

        else -> error("Unsupported Xray bean: ${bean.javaClass.simpleName}")
    }

    outbound.put("streamSettings", buildXrayStreamSettings(bean, downloadMappedEndpoint))
    return outbound
}

private fun buildXrayStreamSettings(
    bean: StandardV2RayBean,
    downloadMappedEndpoint: Pair<String, Int>?,
): JSONObject {
    val stream = JSONObject()
    val network = when (bean.type?.lowercase()) {
        "xhttp", "splithttp" -> "xhttp"
        "ws" -> "ws"
        "grpc" -> "grpc"
        "http" -> "http"
        "httpupgrade" -> "httpupgrade"
        "quic" -> "quic"
        else -> "raw"
    }
    stream.put("network", network)

    // Transport settings
    when (network) {
        "xhttp" -> {
            val xhttp = JSONObject()
            val effectiveHost = bean.host.takeIf { it.isNotBlank() }
                ?: if (!bean.serverAddress.isIpAddress()) bean.serverAddress else ""
            if (effectiveHost.isNotBlank()) {
                xhttp.put("host", effectiveHost)
            }
            xhttp.put("path", bean.path.takeIf { it.isNotBlank() } ?: "/")
            xhttp.put("mode", bean.xhttpMode.takeIf { !it.isNullOrBlank() } ?: "auto")

            if (!bean.xhttpExtra.isNullOrBlank()) {
                try {
                    val extraObj = JSONObject(bean.xhttpExtra)
                    if (downloadMappedEndpoint != null) {
                        extraObj.optJSONObject("downloadSettings")?.let { dl ->
                            val origAddr = dl.optString("address", "")
                            // Preserve original domain as SNI before remapping address to 127.0.0.1
                            if (origAddr.isNotBlank() && !origAddr.isIpAddress()) {
                                dl.optJSONObject("tlsSettings")?.let { tls ->
                                    if (tls.optString("serverName", "").isBlank()) {
                                        tls.put("serverName", origAddr)
                                    }
                                }
                                dl.optJSONObject("realitySettings")?.let { reality ->
                                    if (reality.optString("serverName", "").isBlank()) {
                                        reality.put("serverName", origAddr)
                                    }
                                }
                                dl.optJSONObject("xhttpSettings")?.let { dlXhttp ->
                                    if (dlXhttp.optString("host", "").isBlank()) {
                                        dlXhttp.put("host", origAddr)
                                    }
                                }
                            }
                            dl.put("address", downloadMappedEndpoint.first)
                            dl.put("port", downloadMappedEndpoint.second)
                        }
                    }
                    xhttp.put("extra", extraObj)
                } catch (_: Exception) {
                    // Ignore malformed user extra JSON instead of crashing startup
                }
            }
            stream.put("xhttpSettings", xhttp)
        }

        "ws" -> {
            stream.put("wsSettings", JSONObject().apply {
                put("path", bean.path.takeIf { it.isNotBlank() } ?: "/")
                if (bean.host.isNotBlank()) {
                    put("host", bean.host)
                    put("headers", JSONObject().put("Host", bean.host))
                }
            })
        }

        "httpupgrade" -> {
            stream.put("httpupgradeSettings", JSONObject().apply {
                put("path", bean.path.takeIf { it.isNotBlank() } ?: "/")
                if (bean.host.isNotBlank()) {
                    put("host", bean.host)
                }
            })
        }

        "grpc" -> {
            stream.put("grpcSettings", JSONObject().apply {
                put("serviceName", bean.path)
            })
        }
    }

    // Security settings (preserve domain SNI even when finalAddress is 127.0.0.1 mapping)
    val effectiveSni = bean.sni.takeIf { it.isNotBlank() }
        ?: bean.host.takeIf { it.isNotBlank() }
        ?: bean.serverAddress

    if (bean.security == "tls" && bean.realityPubKey.isNotBlank()) {
        stream.put("security", "reality")
        stream.put("realitySettings", JSONObject().apply {
            put("serverName", effectiveSni)
            put("fingerprint", bean.utlsFingerprint.takeIf { it.isNotBlank() } ?: "chrome")
            put("publicKey", bean.realityPubKey)
            put("shortId", bean.realityShortId)
            put("spiderX", "")
        })
    } else if (bean.security == "tls") {
        stream.put("security", "tls")
        stream.put("tlsSettings", JSONObject().apply {
            put("serverName", effectiveSni)
            put("allowInsecure", bean.allowInsecure || DataStore.globalAllowInsecure)
            if (bean.alpn.isNotBlank()) {
                put("alpn", JSONArray(bean.alpn.listByLineOrComma()))
            }
            if (bean.utlsFingerprint.isNotBlank()) {
                put("fingerprint", bean.utlsFingerprint)
            }
            if (bean.enableECH && bean.echConfig.isNotBlank()) {
                put("echConfigList", bean.echConfig.trim())
            }
        })
    } else {
        stream.put("security", "none")
    }

    return stream
}
