package com.fluxengine.app.background

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.fluxengine.app.FluxApp

/**
 * Device-restart recovery (§11): enqueued on BOOT_COMPLETED so interrupted
 * transfers are re-classified and resumed after a reboot, without assuming
 * a sticky service survived (§14).
 */
class RecoveryWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? FluxApp ?: return Result.success()
        return try {
            val autoResume = app.settings.autoResumeNow()
            app.manager.recoverAll(autoResume = autoResume)
            Result.success()
        } catch (e: Exception) {
            Result.retry()
        }
    }

    companion object {
        private const val UNIQUE_NAME = "flux-recovery"

        fun enqueue(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_NAME,
                ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<RecoveryWorker>().build(),
            )
        }
    }
}
