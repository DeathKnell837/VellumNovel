package com.deathknell.vellumnovel.data.work

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.deathknell.vellumnovel.VellumApplication
import java.util.concurrent.TimeUnit

class ChapterCheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        // A failed check waits for its next turn. Trying again at once would only bother the site.
        (applicationContext as? VellumApplication)?.container?.care?.checks?.check(byItself = true)
        return Result.success()
    }
}

class AutoBackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val backups = (applicationContext as? VellumApplication)?.container?.care?.backups ?: return Result.success()
        return if (backups.autoBackup() || runAttemptCount >= 2) Result.success() else Result.retry()
    }
}

/** Puts the plans from [WorkPlans] into WorkManager. */
class CareScheduler(private val context: Context) {

    fun chapterChecks(plan: RepeatPlan?) = apply(CHECKS, plan) { p ->
        PeriodicWorkRequestBuilder<ChapterCheckWorker>(p.everyHours, TimeUnit.HOURS)
            .setInitialDelay(p.everyHours, TimeUnit.HOURS)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(if (p.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                    .setRequiresBatteryNotLow(true)
                    .setRequiresCharging(p.chargingOnly)
                    .build()
            )
            .build()
    }

    fun autoBackup(plan: RepeatPlan?) = apply(BACKUP, plan) { p ->
        PeriodicWorkRequestBuilder<AutoBackupWorker>(p.everyHours, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
            .build()
    }

    private fun apply(name: String, plan: RepeatPlan?, request: (RepeatPlan) -> androidx.work.PeriodicWorkRequest) {
        runCatching {
            val work = WorkManager.getInstance(context)
            // UPDATE keeps the clock running, so opening the app does not push the next check away.
            if (plan == null) work.cancelUniqueWork(name)
            else work.enqueueUniquePeriodicWork(name, ExistingPeriodicWorkPolicy.UPDATE, request(plan))
        }
    }

    companion object {
        const val CHECKS = "chapter_checks"
        const val BACKUP = "auto_backup"
    }
}
