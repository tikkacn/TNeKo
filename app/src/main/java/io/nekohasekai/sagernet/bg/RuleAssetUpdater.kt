package io.nekohasekai.sagernet.bg

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy.UPDATE
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequest
import androidx.work.WorkerParameters
import androidx.work.multiprocess.RemoteWorkManager
import io.nekohasekai.sagernet.SagerNet
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.ktx.app
import moe.matsuri.nb4a.RuleSetManager
import java.util.concurrent.TimeUnit

object RuleAssetUpdater {

    private const val WORK_NAME = "RuleAssetUpdater"

    fun reconfigureUpdater() {
        val workManager = RemoteWorkManager.getInstance(app)
        if (!DataStore.ruleAssetAutoUpdate) {
            workManager.cancelUniqueWork(WORK_NAME)
            return
        }

        val intervalMinutes = DataStore.ruleAssetAutoUpdateDelay.toLong().coerceAtLeast(60L)
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = PeriodicWorkRequest.Builder(
            UpdateTask::class.java,
            intervalMinutes,
            TimeUnit.MINUTES
        )
            .setConstraints(constraints)
            .build()

        workManager.enqueueUniquePeriodicWork(WORK_NAME, UPDATE, request)
    }

    class UpdateTask(
        appContext: Context,
        params: WorkerParameters,
    ) : CoroutineWorker(appContext, params) {

        override suspend fun doWork(): Result {
            if (!DataStore.ruleAssetAutoUpdate) {
                return Result.success()
            }

            return try {
                Logs.i("RuleAssetUpdater: checking rule-set & geo updates...")
                val summary = RuleSetManager.updateAllAssets(force = false)
                Logs.i(
                    "RuleAssetUpdater: done (updated=${summary.updatedCount}, skipped=${summary.skippedCount}, failed=${summary.failedCount})"
                )
                if (summary.updatedCount > 0) {
                    DataStore.ruleAssetLastUpdated = System.currentTimeMillis() / 1000L
                    if (DataStore.serviceState.connected) {
                        SagerNet.reloadService()
                    }
                }
                Result.success()
            } catch (e: Exception) {
                Logs.w("RuleAssetUpdater failed", e)
                Result.retry()
            }
        }
    }

}
