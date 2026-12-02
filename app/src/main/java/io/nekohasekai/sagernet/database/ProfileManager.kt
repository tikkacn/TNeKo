package io.nekohasekai.sagernet.database

import android.database.sqlite.SQLiteCantOpenDatabaseException
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.aidl.TrafficData
import io.nekohasekai.sagernet.fmt.AbstractBean
import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.ktx.app
import io.nekohasekai.sagernet.ktx.applyDefaultValues
import java.io.IOException
import java.sql.SQLException
import java.util.*


object ProfileManager {

    interface Listener {
        suspend fun onAdd(profile: ProxyEntity)
        suspend fun onUpdated(data: TrafficData)
        suspend fun onUpdated(profile: ProxyEntity, noTraffic: Boolean)
        suspend fun onRemoved(groupId: Long, profileId: Long)
    }

    interface RuleListener {
        suspend fun onAdd(rule: RuleEntity)
        suspend fun onUpdated(rule: RuleEntity)
        suspend fun onRemoved(ruleId: Long)
        suspend fun onCleared()
    }

    private val listeners = ArrayList<Listener>()
    private val ruleListeners = ArrayList<RuleListener>()

    suspend fun iterator(what: suspend Listener.() -> Unit) {
        synchronized(listeners) {
            listeners.toList()
        }.forEach { listener ->
            what(listener)
        }
    }

    suspend fun ruleIterator(what: suspend RuleListener.() -> Unit) {
        val ruleListeners = synchronized(ruleListeners) {
            ruleListeners.toList()
        }
        for (listener in ruleListeners) {
            what(listener)
        }
    }

    fun addListener(listener: Listener) {
        synchronized(listeners) {
            listeners.add(listener)
        }
    }

    fun removeListener(listener: Listener) {
        synchronized(listeners) {
            listeners.remove(listener)
        }
    }

    fun addListener(listener: RuleListener) {
        synchronized(ruleListeners) {
            ruleListeners.add(listener)
        }
    }

    fun removeListener(listener: RuleListener) {
        synchronized(ruleListeners) {
            ruleListeners.remove(listener)
        }
    }

    suspend fun createProfile(groupId: Long, bean: AbstractBean): ProxyEntity {
        bean.applyDefaultValues()

        val profile = ProxyEntity(groupId = groupId).apply {
            id = 0
            putBean(bean)
            userOrder = SagerDatabase.proxyDao.nextOrder(groupId) ?: 1
        }
        profile.id = SagerDatabase.proxyDao.addProxy(profile)
        iterator { onAdd(profile) }
        return profile
    }

    suspend fun updateProfile(profile: ProxyEntity) {
        SagerDatabase.proxyDao.updateProxy(profile)
        iterator { onUpdated(profile, false) }
    }

    suspend fun updateProfile(profiles: List<ProxyEntity>) {
        SagerDatabase.proxyDao.updateProxy(profiles)
        profiles.forEach {
            iterator { onUpdated(it, false) }
        }
    }

    suspend fun deleteProfile2(groupId: Long, profileId: Long) {
        if (SagerDatabase.proxyDao.deleteById(profileId) == 0) return
        if (DataStore.selectedProxy == profileId) {
            DataStore.selectedProxy = 0L
        }
    }

    suspend fun deleteProfile(groupId: Long, profileId: Long) {
        if (SagerDatabase.proxyDao.deleteById(profileId) == 0) return
        if (DataStore.selectedProxy == profileId) {
            DataStore.selectedProxy = 0L
        }
        iterator { onRemoved(groupId, profileId) }
        if (SagerDatabase.proxyDao.countByGroup(groupId) > 1) {
            GroupManager.rearrange(groupId)
        }
    }

    fun getProfile(profileId: Long): ProxyEntity? {
        if (profileId == 0L) return null
        return try {
            SagerDatabase.proxyDao.getById(profileId)
        } catch (ex: SQLiteCantOpenDatabaseException) {
            throw IOException(ex)
        } catch (ex: SQLException) {
            Logs.w(ex)
            null
        }
    }

    fun getProfiles(profileIds: List<Long>): List<ProxyEntity> {
        if (profileIds.isEmpty()) return listOf()
        return try {
            SagerDatabase.proxyDao.getEntities(profileIds)
        } catch (ex: SQLiteCantOpenDatabaseException) {
            throw IOException(ex)
        } catch (ex: SQLException) {
            Logs.w(ex)
            listOf()
        }
    }

    // postUpdate: post to listeners, don't change the DB

    suspend fun postUpdate(profileId: Long, noTraffic: Boolean = false) {
        postUpdate(getProfile(profileId) ?: return, noTraffic)
    }

    suspend fun postUpdate(profile: ProxyEntity, noTraffic: Boolean = false) {
        iterator { onUpdated(profile, noTraffic) }
    }

    suspend fun postUpdate(data: TrafficData) {
        iterator { onUpdated(data) }
    }

    suspend fun createRule(rule: RuleEntity, post: Boolean = true): RuleEntity {
        rule.userOrder = SagerDatabase.rulesDao.nextOrder() ?: 1
        rule.id = SagerDatabase.rulesDao.createRule(rule)
        if (post) {
            ruleIterator { onAdd(rule) }
        }
        return rule
    }

    suspend fun updateRule(rule: RuleEntity) {
        SagerDatabase.rulesDao.updateRule(rule)
        ruleIterator { onUpdated(rule) }
    }

    suspend fun deleteRule(ruleId: Long) {
        SagerDatabase.rulesDao.deleteById(ruleId)
        ruleIterator { onRemoved(ruleId) }
    }

    suspend fun deleteRules(rules: List<RuleEntity>) {
        SagerDatabase.rulesDao.deleteRules(rules)
        ruleIterator {
            rules.forEach {
                onRemoved(it.id)
            }
        }
    }

    suspend fun getRules(): List<RuleEntity> {
        var rules = SagerDatabase.rulesDao.allRules()
        if (rules.isEmpty() && !DataStore.rulesFirstCreate) {
            DataStore.rulesFirstCreate = true
            applyRoutePreset(DataStore.routeMode, notify = false)
            rules = SagerDatabase.rulesDao.allRules()
        }
        return rules
    }

    suspend fun applyRoutePreset(mode: Int, notify: Boolean = true) {
        DataStore.routeMode = mode
        DataStore.rulesFirstCreate = true
        SagerDatabase.rulesDao.reset()

        val presets = when (mode) {
            io.nekohasekai.sagernet.RouteMode.BLACKLIST -> listOf(
                RuleEntity(
                    name = app.getString(R.string.route_opt_block_quic),
                    port = "443",
                    network = "udp",
                    outbound = -2,
                    enabled = false,
                ),
                RuleEntity(
                    name = app.getString(R.string.ruleset_ads),
                    domains = "ruleset:ads",
                    outbound = -2,
                    enabled = true,
                ),
                RuleEntity(
                    name = app.getString(R.string.ruleset_private),
                    domains = "ruleset:private",
                    ip = "ruleset:privateip",
                    outbound = -1,
                    enabled = true,
                ),
                RuleEntity(
                    name = app.getString(R.string.ruleset_ai),
                    domains = "ruleset:ai",
                    outbound = 0,
                    enabled = true,
                ),
                RuleEntity(
                    name = app.getString(R.string.ruleset_telegramip),
                    ip = "ruleset:telegramip",
                    outbound = 0,
                    enabled = true,
                ),
                RuleEntity(
                    name = app.getString(R.string.ruleset_gfw),
                    domains = "ruleset:gfw",
                    outbound = 0,
                    enabled = true,
                ),
                RuleEntity(
                    name = app.getString(R.string.ruleset_proxy),
                    domains = "ruleset:proxy",
                    outbound = 0,
                    enabled = true,
                ),
                RuleEntity(
                    name = app.getString(R.string.ruleset_media),
                    domains = "ruleset:media",
                    outbound = 0,
                    enabled = true,
                ),
            )

            io.nekohasekai.sagernet.RouteMode.GLOBAL -> listOf(
                RuleEntity(
                    name = app.getString(R.string.ruleset_ads),
                    domains = "ruleset:ads",
                    outbound = -2,
                    enabled = false,
                ),
                RuleEntity(
                    name = app.getString(R.string.ruleset_private),
                    domains = "ruleset:private",
                    ip = "ruleset:privateip",
                    outbound = -1,
                    enabled = true,
                ),
            )

            else -> listOf(
                RuleEntity(
                    name = app.getString(R.string.route_opt_block_quic),
                    port = "443",
                    network = "udp",
                    outbound = -2,
                    enabled = false,
                ),
                RuleEntity(
                    name = app.getString(R.string.ruleset_ads),
                    domains = "ruleset:ads",
                    outbound = -2,
                    enabled = true,
                ),
                RuleEntity(
                    name = app.getString(R.string.ruleset_private),
                    domains = "ruleset:private",
                    ip = "ruleset:privateip",
                    outbound = -1,
                    enabled = true,
                ),
                RuleEntity(
                    name = app.getString(R.string.ruleset_ai),
                    domains = "ruleset:ai",
                    outbound = 0,
                    enabled = true,
                ),
                RuleEntity(
                    name = app.getString(R.string.ruleset_telegramip),
                    ip = "ruleset:telegramip",
                    outbound = 0,
                    enabled = true,
                ),
                RuleEntity(
                    name = app.getString(R.string.ruleset_gfw),
                    domains = "ruleset:gfw\nruleset:proxy",
                    outbound = 0,
                    enabled = true,
                ),
                RuleEntity(
                    name = app.getString(R.string.ruleset_youtube),
                    domains = "ruleset:youtube",
                    outbound = 0,
                    enabled = false,
                ),
                RuleEntity(
                    name = app.getString(R.string.ruleset_netflix),
                    domains = "ruleset:netflix",
                    outbound = 0,
                    enabled = false,
                ),
                RuleEntity(
                    name = app.getString(R.string.ruleset_disney),
                    domains = "ruleset:disney",
                    outbound = 0,
                    enabled = false,
                ),
                RuleEntity(
                    name = app.getString(R.string.ruleset_tiktok),
                    domains = "ruleset:tiktok",
                    outbound = 0,
                    enabled = false,
                ),
                RuleEntity(
                    name = app.getString(R.string.ruleset_apple_cn),
                    domains = "ruleset:apple-cn\nruleset:microsoft-cn\nruleset:google-cn",
                    outbound = -1,
                    enabled = true,
                ),
                RuleEntity(
                    name = app.getString(R.string.ruleset_games_cn),
                    domains = "ruleset:games-cn",
                    outbound = -1,
                    enabled = true,
                ),
                RuleEntity(
                    name = app.getString(R.string.ruleset_cn),
                    domains = "ruleset:cn",
                    outbound = -1,
                    enabled = true,
                ),
                RuleEntity(
                    name = app.getString(R.string.ruleset_cnip),
                    ip = "ruleset:cnip",
                    outbound = -1,
                    enabled = true,
                ),
            )
        }

        presets.forEach { rule ->
            createRule(rule, post = false)
        }
        if (notify) {
            ruleIterator { onCleared() }
        }
    }

}
