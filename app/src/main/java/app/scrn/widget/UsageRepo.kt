package app.scrn.widget

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.os.Process
import java.util.Calendar

/**
 * Сырые данные: активное время по минутам за последние (days + 1) суток + сегодня.
 * minuteMs[i] — сколько миллисекунд экран был занят приложением в минуту i
 * (минута 0 = локальная полночь startMs).
 */
class UsageSnapshot(
    val startMs: Long,
    val minuteMs: LongArray,
    val nowIdx: Int,
    val todayIdx: Int,
    /** Сегодня: название → мс, по убыванию. */
    val appsToday: List<Pair<String, Long>>,
    /** Вчера к этому же времени: название → мс (для ▲/▼). */
    val appsYesterday: Map<String, Long>,
)

object UsageRepo {
    private const val MIN = 60_000L
    private const val DAY_MIN = 1440

    // Константы событий (часть из них появилась только в API 28).
    private const val RESUMED = 1
    private const val PAUSED = 2
    private const val SCREEN_OFF = 16
    private const val KEYGUARD_SHOWN = 17

    fun hasAccess(ctx: Context): Boolean {
        val ops = ctx.getSystemService(AppOpsManager::class.java)!!
        val mode = if (Build.VERSION.SDK_INT >= 29)
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        else
            @Suppress("DEPRECATION")
            ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        return mode == AppOpsManager.MODE_ALLOWED
    }

    /** rangeDays — сколько суток видно на графике (1 или 7). */
    fun load(ctx: Context, rangeDays: Int): UsageSnapshot {
        val now = System.currentTimeMillis()
        val cal = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        val todayStart = cal.timeInMillis
        // +1 сутки, чтобы скользящее 24-часовое окно было полным с самого начала графика.
        cal.add(Calendar.DAY_OF_YEAR, -(rangeDays + 1))
        val start = cal.timeInMillis

        val nowIdx = ((now - start) / MIN).toInt()
        val todayIdx = ((todayStart - start) / MIN).toInt()
        val minuteMs = LongArray(nowIdx + 1)

        val yStart = todayStart - DAY_MIN * MIN
        val yEnd = now - DAY_MIN * MIN
        val today = HashMap<String, Long>()
        val yesterday = HashMap<String, Long>()
        val ignore = ignoredPackages(ctx)

        fun span(pkg: String, a0: Long, b0: Long) {
            if (pkg in ignore) return
            val a = maxOf(a0, start)
            val b = minOf(b0, now)
            if (b <= a) return
            var t = a
            while (t < b) {
                val i = ((t - start) / MIN).toInt()
                val minuteEnd = start + (i + 1) * MIN
                val e = minOf(b, minuteEnd)
                if (i in minuteMs.indices) minuteMs[i] = minOf(MIN, minuteMs[i] + (e - t))
                t = e
            }
            overlap(a, b, todayStart, now).let { if (it > 0) today.merge(pkg, it, Long::plus) }
            overlap(a, b, yStart, yEnd).let { if (it > 0) yesterday.merge(pkg, it, Long::plus) }
        }

        val usm = ctx.getSystemService(UsageStatsManager::class.java)!!
        val events = usm.queryEvents(start, now)
        val e = UsageEvents.Event()
        var cur: String? = null
        var curStart = 0L
        fun close(t: Long) {
            cur?.let { span(it, curStart, t) }
            cur = null
        }
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            when (e.eventType) {
                RESUMED -> if (e.packageName != cur) {
                    close(e.timeStamp); cur = e.packageName; curStart = e.timeStamp
                }
                PAUSED -> if (e.packageName == cur) close(e.timeStamp)
                SCREEN_OFF, KEYGUARD_SHOWN -> close(e.timeStamp)
            }
        }
        val interactive = ctx.getSystemService(PowerManager::class.java)!!.isInteractive
        if (interactive) close(now) else cur = null

        val pm = ctx.packageManager
        val label = { pkg: String -> labelOf(pm, pkg) }
        return UsageSnapshot(
            startMs = start,
            minuteMs = minuteMs,
            nowIdx = nowIdx,
            todayIdx = todayIdx,
            appsToday = today.entries.sortedByDescending { it.value }.map { label(it.key) to it.value },
            appsYesterday = yesterday.mapKeys { label(it.key) },
        )
    }

    private fun overlap(a: Long, b: Long, c: Long, d: Long) = maxOf(0L, minOf(b, d) - maxOf(a, c))

    /** Рабочий стол и системный UI не считаем экранным временем. */
    private fun ignoredPackages(ctx: Context): Set<String> {
        val set = hashSetOf("com.android.systemui", "android")
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        ctx.packageManager.queryIntentActivities(home, 0).forEach { set += it.activityInfo.packageName }
        return set
    }

    private val labels = HashMap<String, String>()
    private fun labelOf(pm: PackageManager, pkg: String): String = labels.getOrPut(pkg) {
        try {
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        } catch (_: Exception) {
            pkg.substringAfterLast('.')
        }
    }
}
