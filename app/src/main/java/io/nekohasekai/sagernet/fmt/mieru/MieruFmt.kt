/******************************************************************************
 * Copyright (C) 2022 by nekohasekai <contact-git@sekai.icu>                  *
 *                                                                            *
 * This program is free software: you can redistribute it and/or modify       *
 * it under the terms of the GNU General Public License as published by       *
 * the Free Software Foundation, either version 3 of the License, or          *
 *  (at your option) any later version.                                       *
 *                                                                            *
 * This program is distributed in the hope that it will be useful,            *
 * but WITHOUT ANY WARRANTY; without even the implied warranty of             *
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the              *
 * GNU General Public License for more details.                               *
 *                                                                            *
 * You should have received a copy of the GNU General Public License          *
 * along with this program. If not, see <http://www.gnu.org/licenses/>.       *
 *                                                                            *
 ******************************************************************************/

package io.nekohasekai.sagernet.fmt.mieru

import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.ktx.isIpAddress
import io.nekohasekai.sagernet.ktx.linkBuilder
import io.nekohasekai.sagernet.ktx.toLink
import io.nekohasekai.sagernet.ktx.toStringPretty
import io.nekohasekai.sagernet.ktx.urlSafe
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject

fun MieruBean.buildMieruConfig(port: Int): String {
    val targetAddr = finalAddress.takeIf { !it.isNullOrBlank() } ?: serverAddress
    val targetPort = if (finalPort > 0) finalPort else serverPort
    val proto = protocol.takeIf { !it.isNullOrBlank() }?.uppercase() ?: "TCP"

    val portBinding = JSONObject().apply {
        val range = portRange?.trim().orEmpty()
        if (range.isNotBlank() && range.contains("-")) {
            put("portRange", range)
        } else {
            put("port", targetPort)
        }
        put("protocol", proto)
    }

    val serverInfo = JSONArray().apply {
        put(JSONObject().apply {
            if (targetAddr.isIpAddress()) {
                put("ipAddress", targetAddr)
            } else {
                put("domainName", targetAddr)
            }
            put("portBindings", JSONArray().put(portBinding))
        })
    }

    val logLevel = when (DataStore.logLevel) {
        0 -> "FATAL"
        1 -> "WARN"
        2 -> "INFO"
        3 -> "DEBUG"
        4 -> "TRACE"
        else -> "INFO"
    }

    return JSONObject().apply {
        put("activeProfile", "default")
        put("socks5Port", port)
        put("loggingLevel", logLevel)
        put("profiles", JSONArray().apply {
            put(JSONObject().apply {
                put("profileName", "default")
                put("user", JSONObject().apply {
                    put("name", username)
                    put("password", password)
                })
                put("servers", serverInfo)
                put("mtu", (mtu ?: 1400).coerceIn(1280, 1400))
                val muxLevel = multiplexing.takeIf { !it.isNullOrBlank() } ?: "MULTIPLEXING_LOW"
                put("multiplexing", JSONObject().apply {
                    put("level", muxLevel)
                })
                val hsMode = handshakeMode.takeIf { !it.isNullOrBlank() } ?: "HANDSHAKE_STANDARD"
                put("handshakeMode", hsMode)
            })
        })
    }.toStringPretty()
}

/**
 * Parses official mierus:// simple sharing links and mieru:// links.
 * Format: mierus://user:pass@host?profile=name&port=2012-2022&protocol=TCP&mtu=1400&multiplexing=MULTIPLEXING_LOW&handshake-mode=HANDSHAKE_STANDARD#name
 */
fun parseMieru(link: String): MieruBean {
    val normalized = link
        .replaceFirst("mierus://", "https://")
        .replaceFirst("mieru://", "https://")
    val url = normalized.toHttpUrlOrNull() ?: error("Invalid mieru link: $link")

    return MieruBean().apply {
        serverAddress = url.host
        username = url.username
        password = url.password
        name = url.fragment?.takeIf { it.isNotBlank() }
            ?: url.queryParameter("profile")?.takeIf { it.isNotBlank() }
            ?: ""

        val portParam = url.queryParameter("port-range")?.takeIf { it.isNotBlank() }
            ?: url.queryParameter("port")?.takeIf { it.isNotBlank() }
        if (!portParam.isNullOrBlank()) {
            if (portParam.contains("-")) {
                portRange = portParam.trim()
                serverPort = portParam.substringBefore("-").trim().toIntOrNull() ?: 443
            } else {
                serverPort = portParam.trim().toIntOrNull() ?: url.port
            }
        } else {
            serverPort = url.port
        }

        url.queryParameter("protocol")?.takeIf { it.isNotBlank() }?.let {
            protocol = it.uppercase()
        }
        url.queryParameter("transport")?.takeIf { it.isNotBlank() }?.let {
            protocol = it.uppercase()
        }
        url.queryParameter("mtu")?.toIntOrNull()?.let {
            mtu = it.coerceIn(1280, 1400)
        }
        url.queryParameter("multiplexing")?.takeIf { it.isNotBlank() }?.let {
            multiplexing = normalizeMieruMultiplexing(it)
        }
        url.queryParameter("handshake-mode")?.takeIf { it.isNotBlank() }?.let {
            handshakeMode = normalizeMieruHandshakeMode(it)
        }
        initializeDefaultValues()
    }
}

fun MieruBean.toUri(): String {
    val builder = linkBuilder()
        .username(username)
        .password(password)
        .host(serverAddress)

    val profileLabel = name.takeIf { it.isNotBlank() } ?: "default"
    builder.addQueryParameter("profile", profileLabel)

    val range = portRange?.trim().orEmpty()
    if (range.isNotBlank() && range.contains("-")) {
        builder.addQueryParameter("port", range)
    } else {
        builder.addQueryParameter("port", serverPort.toString())
    }
    builder.addQueryParameter("protocol", protocol.takeIf { !it.isNullOrBlank() }?.uppercase() ?: "TCP")
    if (mtu != null && mtu != 1400) {
        builder.addQueryParameter("mtu", mtu.toString())
    }
    if (!multiplexing.isNullOrBlank() && multiplexing != "MULTIPLEXING_LOW") {
        builder.addQueryParameter("multiplexing", multiplexing)
    }
    if (!handshakeMode.isNullOrBlank() && handshakeMode != "HANDSHAKE_STANDARD") {
        builder.addQueryParameter("handshake-mode", handshakeMode)
    }
    if (name.isNotBlank()) {
        builder.encodedFragment(name.urlSafe())
    }
    return builder.toLink("mierus", false)
}

fun normalizeMieruMultiplexing(raw: String): String {
    return when (raw.trim().uppercase()) {
        "OFF", "NONE", "MULTIPLEXING_OFF" -> "MULTIPLEXING_OFF"
        "LOW", "MULTIPLEXING_LOW" -> "MULTIPLEXING_LOW"
        "MIDDLE", "MEDIUM", "MULTIPLEXING_MIDDLE" -> "MULTIPLEXING_MIDDLE"
        "HIGH", "MULTIPLEXING_HIGH" -> "MULTIPLEXING_HIGH"
        else -> "MULTIPLEXING_LOW"
    }
}

fun normalizeMieruHandshakeMode(raw: String): String {
    return when (raw.trim().uppercase()) {
        "NO_WAIT", "NOWAIT", "HANDSHAKE_NO_WAIT" -> "HANDSHAKE_NO_WAIT"
        else -> "HANDSHAKE_STANDARD"
    }
}
