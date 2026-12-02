package moe.matsuri.nb4a

import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.SagerNet
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.ktx.app
import io.nekohasekai.sagernet.ktx.filterIsInstance
import io.nekohasekai.sagernet.ktx.getStr
import libcore.Libcore
import moe.matsuri.nb4a.utils.Util
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream

object RuleSetManager {

    const val RULESET_REPO = "DustinWin/ruleset_geodata"
    const val RULESET_TAG = "sing-box-ruleset"
    private const val VERSION_FILE = "ruleset.version.txt"

    data class RuleSetSpec(
        val id: String,
        val nameRes: Int,
        val isIpOnly: Boolean = false,
        val defaultOutbound: Long = 0L, // 0 = proxy, -1 = direct, -2 = block
    )

    data class UpdateSummary(
        val updatedCount: Int,
        val skippedCount: Int,
        val failedCount: Int,
        val lastError: String? = null,
    )

    val builtinRuleSets = listOf(
        RuleSetSpec("ads", R.string.ruleset_ads, false, -2L),
        RuleSetSpec("private", R.string.ruleset_private, false, -1L),
        RuleSetSpec("privateip", R.string.ruleset_privateip, true, -1L),
        RuleSetSpec("ai", R.string.ruleset_ai, false, 0L),
        RuleSetSpec("telegramip", R.string.ruleset_telegramip, true, 0L),
        RuleSetSpec("gfw", R.string.ruleset_gfw, false, 0L),
        RuleSetSpec("proxy", R.string.ruleset_proxy, false, 0L),
        RuleSetSpec("youtube", R.string.ruleset_youtube, false, 0L),
        RuleSetSpec("netflix", R.string.ruleset_netflix, false, 0L),
        RuleSetSpec("disney", R.string.ruleset_disney, false, 0L),
        RuleSetSpec("tiktok", R.string.ruleset_tiktok, false, 0L),
        RuleSetSpec("media", R.string.ruleset_media, false, 0L),
        RuleSetSpec("apple-cn", R.string.ruleset_apple_cn, false, -1L),
        RuleSetSpec("microsoft-cn", R.string.ruleset_microsoft_cn, false, -1L),
        RuleSetSpec("google-cn", R.string.ruleset_google_cn, false, -1L),
        RuleSetSpec("games-cn", R.string.ruleset_games_cn, false, -1L),
        RuleSetSpec("cn", R.string.ruleset_cn, false, -1L),
        RuleSetSpec("cnip", R.string.ruleset_cnip, true, -1L),
    )

    private val specById = builtinRuleSets.associateBy { it.id }

    fun getRuleSetDir(): File {
        return File(SagerNet.application.externalAssets, "ruleset").apply {
            if (!exists()) mkdirs()
        }
    }

    fun getRuleSetFile(id: String): File {
        val cleanId = id.removePrefix("ruleset:").removeSuffix(".srs").trim()
        return File(getRuleSetDir(), "$cleanId.srs")
    }

    fun isIpOnly(id: String): Boolean {
        val cleanId = id.removePrefix("ruleset:").removeSuffix(".srs").trim()
        specById[cleanId]?.let { return it.isIpOnly }
        return cleanId.endsWith("ip", ignoreCase = true)
    }

    fun getVersionFile(): File = File(getRuleSetDir(), VERSION_FILE)

    fun getLocalVersion(): String {
        val f = getVersionFile()
        if (!f.isFile) return "<unknown>"
        return runCatching { f.readText().trim().takeIf { it.isNotBlank() } ?: "<unknown>" }
            .getOrDefault("<unknown>")
    }

    fun isValidSrsFile(file: File): Boolean {
        if (!file.isFile || file.length() < 5L) return false
        return try {
            FileInputStream(file).use { input ->
                val header = ByteArray(3)
                input.read(header) == 3 &&
                    header[0] == 'S'.code.toByte() &&
                    header[1] == 'R'.code.toByte() &&
                    header[2] == 'S'.code.toByte()
            }
        } catch (_: Exception) {
            false
        }
    }

    @Synchronized
    fun ensureExtracted() {
        val dir = getRuleSetDir()
        val assetManager = SagerNet.application.assets
        val bundledFiles = runCatching { assetManager.list("ruleset")?.toSet() ?: emptySet() }
            .getOrDefault(emptySet())
        if (bundledFiles.isEmpty()) return

        val apkVersion = runCatching {
            assetManager.open("ruleset/$VERSION_FILE").bufferedReader().use { it.readText().trim() }
        }.getOrDefault("")

        val localVersion = getLocalVersion()
        val shouldUpgradeAll = apkVersion.isNotBlank() &&
            localVersion != "Custom" &&
            (localVersion == "<unknown>" || apkVersion > localVersion)

        var extractedAny = false
        for (spec in builtinRuleSets) {
            val assetName = "${spec.id}.srs"
            if (assetName !in bundledFiles) continue
            val dst = File(dir, assetName)
            if (shouldUpgradeAll || !isValidSrsFile(dst)) {
                val tmp = File(dir, "$assetName.tmp")
                try {
                    assetManager.open("ruleset/$assetName").use { input ->
                        tmp.outputStream().use { output ->
                            input.copyTo(output)
                        }
                    }
                    if (isValidSrsFile(tmp)) {
                        if (dst.exists()) dst.delete()
                        tmp.renameTo(dst)
                        extractedAny = true
                    } else {
                        tmp.delete()
                    }
                } catch (e: Exception) {
                    tmp.delete()
                    Logs.w("Extract ruleset $assetName failed", e)
                }
            }
        }

        if ((shouldUpgradeAll || extractedAny) && apkVersion.isNotBlank() && localVersion != "Custom") {
            runCatching { getVersionFile().writeText(apkVersion) }
        }
    }

    fun updateAllRuleSets(force: Boolean = false): UpdateSummary {
        ensureExtracted()
        val dir = getRuleSetDir()
        val localVersion = getLocalVersion()
        var updated = 0
        var skipped = 0
        var failed = 0
        var lastError: String? = null

        val client = Libcore.newHttpClient().apply {
            modernTLS()
            keepAlive()
            trySocks5(DataStore.mixedPort)
        }

        try {
            val metaResp = client.newRequest().apply {
                setURL("https://api.github.com/repos/$RULESET_REPO/releases/tags/$RULESET_TAG")
            }.execute()
            val release = JSONObject(Util.getStringBox(metaResp.contentString))
            val remoteVersion = release.optString("published_at", "").ifBlank {
                release.optString("tag_name", "")
            }

            val allLocalValid = builtinRuleSets.all { isValidSrsFile(File(dir, "${it.id}.srs")) }
            if (!force && remoteVersion.isNotBlank() && remoteVersion == localVersion && allLocalValid) {
                return UpdateSummary(0, builtinRuleSets.size, 0)
            }

            val assetUrlMap = HashMap<String, String>()
            val assetsArr = release.optJSONArray("assets")
            if (assetsArr != null) {
                for (assetObj in assetsArr.filterIsInstance<JSONObject>()) {
                    val name = assetObj.getStr("name") ?: continue
                    val url = assetObj.getStr("browser_download_url") ?: continue
                    assetUrlMap[name] = url
                }
            }

            for (spec in builtinRuleSets) {
                val fileName = "${spec.id}.srs"
                val url = assetUrlMap[fileName]
                    ?: "https://github.com/$RULESET_REPO/releases/download/$RULESET_TAG/$fileName"
                val dst = File(dir, fileName)
                val tmp = File(dir, "$fileName.tmp")
                try {
                    val resp = client.newRequest().apply {
                        setURL(url)
                    }.execute()
                    resp.writeTo(tmp.canonicalPath)
                    if (!isValidSrsFile(tmp)) {
                        tmp.delete()
                        throw IllegalStateException("Invalid SRS binary for $fileName")
                    }
                    if (dst.exists()) dst.delete()
                    if (!tmp.renameTo(dst)) {
                        tmp.copyTo(dst, overwrite = true)
                        tmp.delete()
                    }
                    updated++
                } catch (e: Exception) {
                    tmp.delete()
                    failed++
                    lastError = e.message ?: e.javaClass.simpleName
                    Logs.w("Update ruleset $fileName failed", e)
                }
            }

            if (failed == 0 && remoteVersion.isNotBlank()) {
                runCatching { getVersionFile().writeText(remoteVersion) }
            }
        } catch (e: Exception) {
            failed = builtinRuleSets.size
            lastError = e.message ?: e.javaClass.simpleName
            Logs.w("Update rulesets metadata failed", e)
        } finally {
            client.close()
        }

        return UpdateSummary(updated, skipped, failed, lastError)
    }

    private data class GeoProvider(val geoipRepo: String, val geositeRepo: String = geoipRepo)

    private val geoProviders = listOf(
        GeoProvider("SagerNet/sing-geoip", "SagerNet/sing-geosite"),
        GeoProvider("soffchen/sing-geoip", "soffchen/sing-geosite"),
        GeoProvider("Chocolate4U/Iran-sing-box-rules"),
        GeoProvider("L11R/antizapret-sing-box-geo"),
    )

    fun updateGeoAssets(): UpdateSummary {
        val provider = geoProviders.getOrElse(DataStore.rulesProvider) { geoProviders[0] }
        val filesDir = SagerNet.application.externalAssets
        val targets = listOf(
            "geoip.db" to provider.geoipRepo,
            "geosite.db" to provider.geositeRepo,
        )

        var updated = 0
        var skipped = 0
        var failed = 0
        var lastError: String? = null

        val client = Libcore.newHttpClient().apply {
            modernTLS()
            keepAlive()
            trySocks5(DataStore.mixedPort)
        }

        try {
            for ((fileName, repo) in targets) {
                val file = File(filesDir, fileName)
                val versionFile = File(filesDir, "${file.nameWithoutExtension}.version.txt")
                val localVersion = if (file.isFile && versionFile.isFile) {
                    runCatching { versionFile.readText().trim() }.getOrDefault("")
                } else {
                    ""
                }
                val tmp = File(filesDir, "$fileName.tmp")
                try {
                    var resp = client.newRequest().apply {
                        setURL("https://api.github.com/repos/$repo/releases/latest")
                    }.execute()
                    val release = JSONObject(Util.getStringBox(resp.contentString))
                    val tagName = release.optString("tag_name", "")
                    if (tagName.isNotBlank() && tagName == localVersion && file.isFile && file.length() > 1024) {
                        skipped++
                        continue
                    }

                    val releaseAssets = release.getJSONArray("assets").filterIsInstance<JSONObject>()
                    val assetToDownload = releaseAssets.find { it.getStr("name") == fileName }
                        ?: throw IllegalStateException("File $fileName not found in release")
                    val downloadUrl = assetToDownload.getStr("browser_download_url")
                        ?: throw IllegalStateException("Missing download url for $fileName")

                    resp = client.newRequest().apply {
                        setURL(downloadUrl)
                    }.execute()
                    resp.writeTo(tmp.canonicalPath)
                    if (!tmp.isFile || tmp.length() < 1024) {
                        tmp.delete()
                        throw IllegalStateException("Downloaded $fileName is empty or corrupt")
                    }
                    if (file.exists()) file.delete()
                    if (!tmp.renameTo(file)) {
                        tmp.copyTo(file, overwrite = true)
                        tmp.delete()
                    }
                    if (tagName.isNotBlank()) {
                        versionFile.writeText(tagName)
                    }
                    updated++
                } catch (e: Exception) {
                    tmp.delete()
                    failed++
                    lastError = e.message ?: e.javaClass.simpleName
                    Logs.w("Update geo asset $fileName failed", e)
                }
            }
        } finally {
            client.close()
        }

        return UpdateSummary(updated, skipped, failed, lastError)
    }

    fun updateAllAssets(force: Boolean = false): UpdateSummary {
        val rs = updateAllRuleSets(force)
        val geo = updateGeoAssets()
        return UpdateSummary(
            updatedCount = rs.updatedCount + geo.updatedCount,
            skippedCount = rs.skippedCount + geo.skippedCount,
            failedCount = rs.failedCount + geo.failedCount,
            lastError = rs.lastError ?: geo.lastError,
        )
    }

    fun displayName(spec: RuleSetSpec): String = app.getString(spec.nameRes)

}
