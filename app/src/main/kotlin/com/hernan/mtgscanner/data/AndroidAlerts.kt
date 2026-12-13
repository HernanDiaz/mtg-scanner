package com.hernan.mtgscanner.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.hernan.mtgscanner.App
import com.hernan.mtgscanner.R
import com.hernan.mtgscanner.ui.AlertScheduler
import com.hernan.mtgscanner.ui.MainActivity
import com.hernan.mtgscanner.ui.alertText
import com.hernan.mtgscanner.ui.alertTitle
import com.hernan.mtgscanner.ui.Res
import com.hernan.mtgscanner.ui.alert_channel
import org.jetbrains.compose.resources.getString
import java.util.concurrent.TimeUnit

/** Comprobación diaria de precios con WorkManager (con internet y batería suficiente). */
class WorkManagerAlertScheduler(private val context: Context) : AlertScheduler {
    override fun update(enabled: Boolean) {
        val wm = WorkManager.getInstance(context)
        if (!enabled) {
            wm.cancelUniqueWork(WORK)
            return
        }
        val request = PeriodicWorkRequestBuilder<PriceAlertWorker>(1, TimeUnit.DAYS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).setRequiresBatteryNotLow(true).build())
            .build()
        wm.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    private companion object {
        const val WORK = "price_alerts"
    }
}

/** Actualiza los precios, comprueba las alertas y avisa con una notificación. */
class PriceAlertWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as App
        if (!PriceAlerts.wanted(app.collection, app.settings)) return Result.success()
        val updated = runCatching {
            app.prices.updateAll(withCardmarketGuide = app.settings.priceKind.value != PriceKind.TREND)
        }
        if (updated.isFailure) return if (runAttemptCount < 3) Result.retry() else Result.failure()
        app.collection.recordValue(CollectionStore.day())
        val alerts = PriceAlerts.check(app.collection, app.settings)
        if (alerts.isNotEmpty()) notify(app, alerts)
        return Result.success()
    }

    private suspend fun notify(context: Context, alerts: List<CollectionStore.AlertEntry>) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val manager = context.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26 && manager.getNotificationChannel(CHANNEL) == null) {
            manager.createNotificationChannel(NotificationChannel(CHANNEL, getString(Res.string.alert_channel),
                NotificationManager.IMPORTANCE_DEFAULT))
        }
        val lines = alerts.map { alertText(it) }
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(alertTitle(alerts.size))
            .setContentText(lines.first())
            .setStyle(NotificationCompat.BigTextStyle().bigText(lines.take(6).joinToString("\n")))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
    }

    private companion object {
        const val CHANNEL = "price_alerts"
        const val NOTIFICATION_ID = 7001
    }
}
