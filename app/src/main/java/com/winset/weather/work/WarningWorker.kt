package com.winset.weather.work

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.winset.weather.MainActivity
import com.winset.weather.R
import com.winset.weather.data.CmaApi
import com.winset.weather.data.Store
import com.winset.weather.widget.WeatherWidget
import java.util.concurrent.TimeUnit

/** Periodically refreshes the current city and notifies on new warnings. */
class WarningWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val store = Store(applicationContext)
        val station = store.savedCities()
            .firstOrNull { it.id == store.currentStationId }
            ?: store.savedCities().firstOrNull()
            ?: return Result.success()
        val bundle = runCatching { if (station.source == "om") com.winset.weather.data.OpenMeteoApi.fetchBundle(station) else CmaApi.fetchBundle(station, store.dataSourceMode) }.getOrElse {
            return Result.retry()
        }
        store.writeCache(bundle)
        runCatching {
            GlanceAppWidgetManager(applicationContext)
                .getGlanceIds(WeatherWidget::class.java)
                .forEach { WeatherWidget().update(applicationContext, it) }
        }
        if (!store.warningNotify) return Result.success()
        val notified = store.notifiedWarningIds()
        val fresh = bundle.warnings.filter { it.id.isNotBlank() && it.id !in notified }
        fresh.forEach { notifyWarning(it.title, it.id.hashCode()) }
        if (bundle.warnings.isNotEmpty()) {
            store.markWarningsNotified(bundle.warnings.map { it.id }.toSet())
        }
        return Result.success()
    }

    private fun notifyWarning(title: String, notificationId: Int) {
        val context = applicationContext
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID, "气象预警", NotificationManager.IMPORTANCE_DEFAULT
        ).apply { description = "当前城市气象预警通知" }
        manager.createNotificationChannel(channel)
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(
            context, notificationId, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("气象预警")
            .setContentText(title)
            .setStyle(NotificationCompat.BigTextStyle().bigText(title))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        manager.notify(notificationId, notification)
    }

    companion object {
        private const val CHANNEL_ID = "weather_warnings"
        private const val WORK_NAME = "warning-check"

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<WarningWorker>(3, TimeUnit.HOURS)
                .setConstraints(
                    Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
                )
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request,
            )
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
        }
    }
}
