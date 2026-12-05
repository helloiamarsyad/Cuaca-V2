package com.example.cuaca

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalTime
import java.time.format.DateTimeFormatter

class WeatherWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                render(context)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private fun allIds(ctx: Context) =
            AppWidgetManager.getInstance(ctx).getAppWidgetIds(ComponentName(ctx, WeatherWidget::class.java))

        private fun updateIntent(ctx: Context, ids: IntArray) =
            Intent(ctx, WeatherWidget::class.java)
                .setAction(AppWidgetManager.ACTION_APPWIDGET_UPDATE)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)

        /** Minta widget memperbarui diri (dipakai saat kota diganti di aplikasi). */
        fun requestUpdate(ctx: Context) {
            val ids = allIds(ctx)
            if (ids.isNotEmpty()) ctx.sendBroadcast(updateIntent(ctx, ids))
        }

        suspend fun render(ctx: Context) {
            val mgr = AppWidgetManager.getInstance(ctx)
            val ids = allIds(ctx)
            if (ids.isEmpty()) return
            val store = Store(ctx)
            val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            val views = RemoteViews(ctx.packageName, R.layout.widget_weather)
            views.setOnClickPendingIntent(
                R.id.w_root,
                PendingIntent.getActivity(ctx, 0, ctx.packageManager.getLaunchIntentForPackage(ctx.packageName), flags)
            )
            views.setOnClickPendingIntent(
                R.id.w_updated,
                PendingIntent.getBroadcast(ctx, 1, updateIntent(ctx, ids), flags)
            )

            val place = store.last
            if (place == null) {
                views.setTextViewText(R.id.w_cond, "Buka aplikasi dulu")
                mgr.partiallyUpdateAppWidget(ids, views)
                return
            }
            val w = try {
                Api.weather(place)
            } catch (e: Exception) {
                views.setTextViewText(R.id.w_cond, "Gagal memuat")
                views.setTextViewText(R.id.w_city, place.name)
                mgr.partiallyUpdateAppWidget(ids, views)
                return
            }

            val u = Units(store.fahrenheit)
            val (icon, label) = wmo(w.code, w.isDay)
            val d = w.days.first()
            views.setTextViewText(R.id.w_icon, icon)
            views.setTextViewText(R.id.w_temp, u.t(w.temp))
            views.setTextViewText(R.id.w_cond, label)
            views.setTextViewText(R.id.w_city, place.name)
            views.setTextViewText(R.id.w_range, "↑ ${u.t(d.max)}  ↓ ${u.t(d.min)}\n💧 ${d.rain}% hari ini")
            views.setTextViewText(R.id.w_updated, "↻ " + LocalTime.now().format(DateTimeFormatter.ofPattern("HH.mm")))
            mgr.updateAppWidget(ids, views)
        }
    }
}
