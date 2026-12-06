package app.scrn.widget

import android.content.Context

object Prefs {
    private fun sp(ctx: Context) = ctx.getSharedPreferences("scrn", Context.MODE_PRIVATE)

    fun rangeDays(ctx: Context) = sp(ctx).getInt("range", 1)
    fun candles(ctx: Context) = sp(ctx).getBoolean("candles", true)

    fun toggleRange(ctx: Context) = sp(ctx).edit().putInt("range", if (rangeDays(ctx) == 1) 7 else 1).apply()
    fun toggleMode(ctx: Context) = sp(ctx).edit().putBoolean("candles", !candles(ctx)).apply()
}
