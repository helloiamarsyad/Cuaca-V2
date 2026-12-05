package com.example.cuaca

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import java.util.concurrent.TimeUnit

object Notifier {
    private const val CHANNEL = "rain"

    fun canPost(ctx: Context) =
        Build.VERSION.SDK_INT < 33 ||
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    fun show(ctx: Context, title: String, text: String) {
        if (!canPost(ctx)) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Peringatan hujan", NotificationManager.IMPORTANCE_DEFAULT)
        )
        val open = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)
        val pi = PendingIntent.getActivity(ctx, 0, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        nm.notify(1, n)
    }
}

class RainWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val store = Store(applicationContext)
        if (!store.rainAlert) return Result.success()
        val place = store.last ?: return Result.success()
        val w = try {
            Api.weather(place)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return Result.retry()
        }
        // jam pertama = jam sekarang; periksa 3 jam berikutnya
        val next = w.hours.drop(1).take(3).firstOrNull {
            it.rain >= 60 || it.code in 51..67 || it.code in 80..82 || it.code >= 95
        }
        if (next != null) {
            val key = "${place.lat},${place.lon},${next.time}"
            if (store.lastAlert != key) {
                store.lastAlert = key
                val jam = "%02d".format(next.time.hour)
                Notifier.show(
                    applicationContext,
                    "Akan hujan ☔",
                    "Perkiraan hujan sekitar $jam.00 di ${place.name} (peluang ${next.rain}%). Bawa payung ya."
                )
            }
        }
        return Result.success()
    }
}

object RainScheduler {
    fun enable(ctx: Context) {
        val req = PeriodicWorkRequestBuilder<RainWorker>(1, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("rain", ExistingPeriodicWorkPolicy.KEEP, req)
    }

    fun disable(ctx: Context) {
        WorkManager.getInstance(ctx).cancelUniqueWork("rain")
    }
}
