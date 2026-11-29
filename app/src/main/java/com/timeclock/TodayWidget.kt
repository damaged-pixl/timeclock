package com.timeclock

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import java.util.Locale

/**
 * Home-screen widget: clock state + today's total, with a punch button so the
 * common in/out never needs the app open. Reads the db directly — same
 * process, tiny table, same as MainActivity. Re-rendered on every reload(),
 * every widget toggle, and the 30-minute system sweep (which also rolls the
 * day total over after midnight).
 */
class TodayWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        updateAll(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_TOGGLE) {
            val db = TimeDb(context)
            val type = if (isClockedIn(db.allPunches())) "out" else "in"
            db.addPunch(type, System.currentTimeMillis())
            Limit.checkAndSchedule(context) // same enforcement refresh as the app
            val armed = Limit.armedToday(context, System.currentTimeMillis()) &&
                isClockedIn(db.allPunches())
            if (armed) LimitService.ensureStarted(context) else LimitService.stopIfNeeded(context)
        }
        updateAll(context)
    }

    companion object {
        const val ACTION_TOGGLE = "com.timeclock.widget.TOGGLE"

        private fun togglePi(ctx: Context): PendingIntent = PendingIntent.getBroadcast(
            ctx, 0, Intent(ctx, TodayWidget::class.java).setAction(ACTION_TOGGLE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        private fun openPi(ctx: Context): PendingIntent = PendingIntent.getActivity(
            ctx, 0, Intent(ctx, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        /** Re-render every placed widget from the db. Main-thread safe (tiny db). */
        fun updateAll(context: Context) {
            val punches = TimeDb(context).allPunches()
            val now = System.currentTimeMillis()
            val clockedIn = isClockedIn(punches)
            val today = totalInRange(punches, floorDay(now), nextDayStart(now), now)
            val rate = context
                .getSharedPreferences("settings", Context.MODE_PRIVATE)
                .getInt("rate_pence", 0)
            val sub = if (rate > 0) {
                val pay = String.format(Locale.UK, "£%.2f", today / 3_600_000.0 * rate / 100.0)
                "Today ${fmtDuration(today)} · $pay"
            } else "Today ${fmtDuration(today)}"

            val views = RemoteViews(context.packageName, R.layout.widget_today).apply {
                setTextViewText(
                    R.id.widget_state,
                    if (clockedIn) "CLOCKED IN · ${fmtClock(punches.last().ts)}" else "CLOCKED OUT"
                )
                setTextViewText(R.id.widget_today, sub)
                setTextViewText(R.id.widget_button, if (clockedIn) "CLOCK OUT" else "CLOCK IN")
                setInt(
                    R.id.widget_button, "setBackgroundResource",
                    if (clockedIn) R.drawable.widget_btn_out else R.drawable.widget_btn_in
                )
                setOnClickPendingIntent(R.id.widget_button, togglePi(context))
                setOnClickPendingIntent(R.id.widget_info, openPi(context))
            }
            val manager = AppWidgetManager.getInstance(context)
            manager.updateAppWidget(
                manager.getAppWidgetIds(ComponentName(context, TodayWidget::class.java)),
                views
            )
        }
    }
}
