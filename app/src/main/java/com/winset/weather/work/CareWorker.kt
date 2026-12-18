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
import com.winset.weather.data.OpenMeteoApi
import com.winset.weather.data.Store
import com.winset.weather.ui.careLine
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * 家人关怀: once each morning, one merged local notification summarizing
 * every remarked city (妈家 / 公司 ...). No remarked city -> no push.
 */
class CareWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val store = Store(applicationContext)
        if (!store.careNotify) return Result.success()
        val noted = store.savedCities().filter { it.note.isNotBlank() }.take(6)
        if (noted.isEmpty()) return Result.success()
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(Calendar.getInstance().time)
        if (store.lastCareDate == today) return Result.success()

        val lines = noted.mapNotNull { station ->
            val bundle = runCatching {
                if (station.source == "om") OpenMeteoApi.fetchBundle(station)
                else CmaApi.fetchBundle(station, store.dataSourceMode)
            }.getOrNull() ?: store.readCache(station.id)
            bundle?.let {
                store.writeCache(it)
                careLine(station.note, it)
            }
        }
        if (lines.isEmpty()) return Result.retry()
        store.lastCareDate = today
        notify(lines)
        return Result.success()
    }

    private fun notify(lines: List<String>) {
        val context = applicationContext
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID, "关怀提醒", NotificationManager.IMPORTANCE_DEFAULT
        ).apply { description = "早上汇总备注城市的天气" }
        manager.createNotificationChannel(channel)
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(
            context, NOTIFICATION_ID, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val body = lines.joinToString("\n")
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("关怀提醒")
            .setContentText(lines.first())
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        manager.notify(NOTIFICATION_ID, notification)
    }

    companion object {
        private const val CHANNEL_ID = "care_reminders"
        private const val WORK_NAME = "care-morning"
        private const val NOTIFICATION_ID = 40040

        /** Daily around 07:30 local time (periodic work may drift a little). */
        fun schedule(context: Context) {
            val now = Calendar.getInstance()
            val next = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 7)
                set(Calendar.MINUTE, 30)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                if (!after(now)) add(Calendar.DAY_OF_YEAR, 1)
            }
            val delayMs = next.timeInMillis - now.timeInMillis
            val request = PeriodicWorkRequestBuilder<CareWorker>(24, TimeUnit.HOURS)
                .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
                .setConstraints(
                    Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
                )
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, request,
            )
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
        }
    }
}
