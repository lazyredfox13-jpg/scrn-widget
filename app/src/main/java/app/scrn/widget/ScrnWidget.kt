package app.scrn.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.widget.RemoteViews
import kotlin.math.roundToInt

class ScrnWidget : AppWidgetProvider() {

    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        async { ids.forEach { update(ctx, mgr, it) } }
        schedule(ctx)
    }

    override fun onAppWidgetOptionsChanged(ctx: Context, mgr: AppWidgetManager, id: Int, options: Bundle) {
        async { update(ctx, mgr, id) }
    }

    override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.action) {
            ACTION_RANGE -> Prefs.toggleRange(ctx)
            ACTION_MODE -> Prefs.toggleMode(ctx)
            ACTION_REFRESH -> Unit
            else -> return super.onReceive(ctx, intent)
        }
        async { updateAll(ctx) }
    }

    override fun onEnabled(ctx: Context) = schedule(ctx)

    override fun onDisabled(ctx: Context) {
        ctx.getSystemService(AlarmManager::class.java)!!.cancel(refreshIntent(ctx))
    }

    /** Работа в фоне, чтобы не блокировать главный поток ресивера. */
    private fun async(block: () -> Unit) {
        val pending = goAsync()
        Thread {
            try { block() } finally { pending.finish() }
        }.start()
    }

    companion object {
        const val ACTION_RANGE = "app.scrn.widget.RANGE"
        const val ACTION_MODE = "app.scrn.widget.MODE"
        const val ACTION_REFRESH = "app.scrn.widget.REFRESH"

        fun updateAll(ctx: Context) {
            val mgr = AppWidgetManager.getInstance(ctx)
            mgr.getAppWidgetIds(ComponentName(ctx, ScrnWidget::class.java)).forEach { update(ctx, mgr, it) }
        }

        /** Попросить виджеты обновиться (из приложения). */
        fun requestUpdate(ctx: Context) =
            ctx.sendBroadcast(Intent(ctx, ScrnWidget::class.java).setAction(ACTION_REFRESH))

        /** Пока экран включён — раз в ~15 минут. Не будит телефон. */
        fun schedule(ctx: Context) {
            ctx.getSystemService(AlarmManager::class.java)!!.setInexactRepeating(
                AlarmManager.ELAPSED_REALTIME,
                SystemClock.elapsedRealtime() + AlarmManager.INTERVAL_FIFTEEN_MINUTES,
                AlarmManager.INTERVAL_FIFTEEN_MINUTES,
                refreshIntent(ctx),
            )
        }

        private fun refreshIntent(ctx: Context) = broadcast(ctx, ACTION_REFRESH, 0)

        private fun broadcast(ctx: Context, action: String, code: Int) = PendingIntent.getBroadcast(
            ctx, code, Intent(ctx, ScrnWidget::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        fun update(ctx: Context, mgr: AppWidgetManager, id: Int) {
            val v = RemoteViews(ctx.packageName, R.layout.widget)
            val openApp = PendingIntent.getActivity(
                ctx, 0, Intent(ctx, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            v.setOnClickPendingIntent(R.id.root, openApp)
            v.setOnClickPendingIntent(R.id.btn_range, broadcast(ctx, ACTION_RANGE, 1))
            v.setOnClickPendingIntent(R.id.btn_mode, broadcast(ctx, ACTION_MODE, 2))
            v.setOnClickPendingIntent(R.id.chart, broadcast(ctx, ACTION_REFRESH, 3))

            val range = Prefs.rangeDays(ctx)
            val candles = Prefs.candles(ctx)
            v.setTextViewText(R.id.btn_range, if (range == 1) "1D" else "7D")
            v.setTextViewText(R.id.btn_mode, if (candles) "CNDL" else "LINE")

            if (!UsageRepo.hasAccess(ctx)) {
                v.setTextViewText(R.id.price, "—")
                v.setTextViewText(R.id.change, "")
                v.setTextViewText(R.id.stats, "НЕТ ДОСТУПА К СТАТИСТИКЕ")
                v.setTextViewText(R.id.apps, "Нажмите, чтобы выдать доступ")
                v.setImageViewBitmap(R.id.chart, null)
                mgr.updateAppWidget(id, v)
                return
            }

            val m = Market(UsageRepo.load(ctx, range), range)
            v.setTextViewText(R.id.price, Fmt.hm(m.price))
            v.setTextViewText(R.id.change, Fmt.change(m))
            v.setTextViewText(R.id.stats, Fmt.stats(m))

            // Размер виджета в dp: ширина — минимальная (портрет), высота — максимальная.
            val o = mgr.getAppWidgetOptions(id)
            val wDp = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 260).takeIf { it > 0 } ?: 260
            val hDp = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 200).takeIf { it > 0 } ?: 200
            // Шапка ≈ 78dp, отступы 24dp; на строки приложений остаётся место только в высоких виджетах.
            val appRows = when {
                hDp >= 300 -> 4
                hDp >= 220 -> 3
                hDp >= 180 -> 2
                else -> 0
            }
            v.setTextViewText(R.id.apps, if (appRows > 0) Fmt.apps(m.snap, appRows) else "")
            v.setViewVisibility(R.id.apps, if (appRows > 0) android.view.View.VISIBLE else android.view.View.GONE)
            val chartDp = (hDp - 24 - 78 - appRows * 14 - (if (appRows > 0) 6 else 0)).coerceAtLeast(50)

            val d = ctx.resources.displayMetrics.density
            val bmp = ChartRenderer.render(m, ((wDp - 24) * d).roundToInt(), (chartDp * d).roundToInt(), d, candles)
            v.setImageViewBitmap(R.id.chart, bmp)
            mgr.updateAppWidget(id, v)
        }
    }
}
