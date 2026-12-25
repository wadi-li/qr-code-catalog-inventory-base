package ru.vdl.catalog

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

class ArchiveWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val ctx = applicationContext
        val p = Prefs(ctx)
        try {
            val file = Archive.build(ctx)
            var info = tr(R.string.ui_2d00e48c396d, file.name, file.length() / 1024)
            if (p.emailEnabled && p.smtpConfigured) {
                try {
                    Archive.sendByEmail(ctx, file)
                    info += tr(R.string.ui_495213efef07, p.mailTo)
                } catch (e: Exception) {
                    info += tr(R.string.ui_e6d2fc280eea, e.message)
                    p.lastArchiveAt = System.currentTimeMillis()
                    p.lastArchiveInfo = info
                    notify(ctx, tr(R.string.ui_fe62fe50f175), e.message ?: tr(R.string.ui_ebc48f166fc9))
                    return@withContext Result.retry()
                }
            }
            p.lastArchiveAt = System.currentTimeMillis()
            p.lastArchiveInfo = info
            notify(ctx, tr(R.string.ui_e04365763e8f), info)
            Result.success()
        } catch (e: Exception) {
            p.lastArchiveInfo = tr(R.string.ui_2536a36676fd, e.message)
            notify(ctx, tr(R.string.ui_f3a01a2a2e76), e.message ?: tr(R.string.ui_6546d8cfdf62))
            Result.retry()
        }
    }

    companion object {
        private const val WORK = "catalog_archive"
        private const val CH = "catalog_archive_ch"

        fun reschedule(ctx: Context) {
            val wm = WorkManager.getInstance(ctx)
            val hours = Prefs(ctx).periodHours
            if (hours <= 0) { wm.cancelUniqueWork(WORK); return }
            val req = PeriodicWorkRequestBuilder<ArchiveWorker>(hours.toLong(), TimeUnit.HOURS)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(
                            if (Prefs(ctx).emailEnabled) NetworkType.CONNECTED else NetworkType.NOT_REQUIRED
                        ).build()
                )
                .setInitialDelay(minOf(hours.toLong(), 1L), TimeUnit.HOURS)
                .build()
            wm.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.UPDATE, req)
        }

        fun notify(ctx: Context, title: String, text: String) {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                nm.createNotificationChannel(
                    NotificationChannel(CH, tr(R.string.ui_23177a40be85), NotificationManager.IMPORTANCE_LOW)
                )
            }
            val n = NotificationCompat.Builder(ctx, CH)
                .setSmallIcon(R.drawable.ic_notify)
                .setContentTitle(title)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentText(text)
                .setAutoCancel(true)
                .build()
            try { nm.notify(1001, n) } catch (_: SecurityException) { }
        }
    }
}
