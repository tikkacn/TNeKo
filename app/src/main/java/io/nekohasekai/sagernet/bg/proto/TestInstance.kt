package io.nekohasekai.sagernet.bg.proto

import io.nekohasekai.sagernet.BuildConfig
import io.nekohasekai.sagernet.bg.GuardedProcessPool
import io.nekohasekai.sagernet.database.ProxyEntity
import io.nekohasekai.sagernet.fmt.buildConfig
import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.ktx.runOnDefaultDispatcher
import kotlinx.coroutines.suspendCancellableCoroutine
import libcore.Libcore
import moe.matsuri.nb4a.net.LocalResolverImpl
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class TestInstance(profile: ProxyEntity, val link: String, private val timeout: Int) :
    BoxInstance(profile) {

    suspend fun doTest(): Int {
        return suspendCancellableCoroutine { c ->
            processes = GuardedProcessPool {
                Logs.w(it)
                runCatching { if (c.isActive) c.resumeWithException(it) }
            }
            c.invokeOnCancellation {
                runOnDefaultDispatcher {
                    runCatching { close() }
                }
            }
            runOnDefaultDispatcher {
                use {
                    try {
                        init()
                        launch()
                        val elapsed = Libcore.urlTest(box, link, timeout)
                        runCatching { if (c.isActive) c.resume(elapsed) }
                    } catch (e: Exception) {
                        runCatching { if (c.isActive) c.resumeWithException(e) }
                    }
                }
            }
        }
    }

    override fun buildConfig() {
        config = buildConfig(profile, true)
    }

    override suspend fun loadConfig() {
        // don't call destroyAllJsi here
        if (BuildConfig.DEBUG) Logs.d(config.config)
        box = Libcore.newSingBoxInstance(config.config, LocalResolverImpl)
    }

}
