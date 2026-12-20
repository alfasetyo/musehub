package com.museaimanager.app.update

import android.content.Context
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.museaimanager.app.notif.MuseNotificationHelper

/**
 * Periodically checks the configured online update manifest in the background
 * and posts a system notification when a newer APK version is published.
 */
class UpdateCheckWorker(
    appContext: Context,
    params: WorkerParameters
) : Worker(appContext, params) {

    override fun doWork(): Result {
        val url = AppUpdater.getManifestUrl(applicationContext)
        if (url.isBlank()) return Result.success()

        val (info, err) = AppUpdater.checkForUpdateSync(applicationContext, url)
        if (err != null) return Result.retry()

        if (info != null) {
            val lastNotified = AppUpdater.getLastNotifiedVersionCode(applicationContext)
            if (info.versionCode > lastNotified) {
                MuseNotificationHelper.showAppUpdateNotification(applicationContext, info)
                AppUpdater.setLastNotifiedVersionCode(applicationContext, info.versionCode)
            }
        }
        return Result.success()
    }
}
