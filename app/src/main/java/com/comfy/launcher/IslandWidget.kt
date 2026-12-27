package com.comfy.launcher

import android.app.AlarmManager
import android.app.ActivityManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.provider.AlarmClock
import android.view.View
import android.widget.RemoteViews
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/** Widget "COMFY Island" — giờ, ngày, pin, RAM, báo thức. Lấy ý tưởng "islands" từ repo smooth. */
class IslandWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { updateOne(context, manager, it) }
    }

    companion object {
        /** Cập nhật mọi widget đang đặt (gọi từ launcher khi đang dùng để pin/RAM luôn mới). */
        fun refresh(context: Context) {
            try {
                val mgr = AppWidgetManager.getInstance(context)
                val ids = mgr.getAppWidgetIds(ComponentName(context, IslandWidget::class.java))
                ids.forEach { updateOne(context, mgr, it) }
            } catch (e: Exception) {}
        }

        private fun updateOne(ctx: Context, mgr: AppWidgetManager, id: Int) {
            val rv = RemoteViews(ctx.packageName, R.layout.widget_island)

            // Pin + trạng thái sạc
            var line = ""
            try {
                val bi = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                val lvl = bi?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
                val scl = bi?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
                val status = bi?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
                val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
                if (lvl >= 0 && scl > 0) line = "Pin ${lvl * 100 / scl}%" + if (charging) " ⚡" else ""
            } catch (e: Exception) {}

            // RAM trống
            try {
                val am = ctx.getSystemService(ActivityManager::class.java)
                val mi = ActivityManager.MemoryInfo()
                am.getMemoryInfo(mi)
                val ram = String.format(Locale.US, "RAM %.1f GB", mi.availMem / 1.0e9)
                line = if (line.isEmpty()) ram else "$line   ·   $ram"
            } catch (e: Exception) {}
            rv.setTextViewText(R.id.w_info, line)

            // Báo thức kế tiếp
            try {
                val alarm = ctx.getSystemService(AlarmManager::class.java)
                val next = alarm?.nextAlarmClock
                if (next != null) {
                    val t = next.triggerTime
                    val now = Calendar.getInstance()
                    val then = Calendar.getInstance().apply { timeInMillis = t }
                    val sameDay = now.get(Calendar.DAY_OF_YEAR) == then.get(Calendar.DAY_OF_YEAR) &&
                        now.get(Calendar.YEAR) == then.get(Calendar.YEAR)
                    val fmt = SimpleDateFormat(if (sameDay) "HH:mm" else "EEE HH:mm", Locale.getDefault())
                    rv.setTextViewText(R.id.w_alarm, "⏰ " + fmt.format(t))
                    rv.setViewVisibility(R.id.w_alarm, View.VISIBLE)
                } else {
                    rv.setViewVisibility(R.id.w_alarm, View.GONE)
                }
            } catch (e: Exception) {
                rv.setViewVisibility(R.id.w_alarm, View.GONE)
            }

            // Chạm widget → mở đồng hồ / báo thức
            try {
                val pi = PendingIntent.getActivity(ctx, 0,
                    Intent(AlarmClock.ACTION_SHOW_ALARMS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                rv.setOnClickPendingIntent(R.id.w_root, pi)
            } catch (e: Exception) {}

            mgr.updateAppWidget(id, rv)
        }
    }
}
