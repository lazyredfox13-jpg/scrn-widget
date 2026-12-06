package app.scrn.widget

/**
 * «Биржа» экранного времени.
 * Цена = экранное время за скользящие последние 24 часа (в часах).
 * Свеча = OHLC этой цены за период (1 ч на 1D, 4 ч на 7D),
 * объём = сколько минут реально было активно в этот период.
 */
class Candle(val startIdx: Int, val o: Float, val h: Float, val l: Float, val c: Float, val volMin: Float) {
    val up get() = c >= o
}

class Market(val snap: UsageSnapshot, val rangeDays: Int) {
    private val pre = LongArray(snap.minuteMs.size + 1).also { p ->
        for (i in snap.minuteMs.indices) p[i + 1] = p[i] + snap.minuteMs[i]
    }

    /** Экранное время за 24 ч, заканчивающиеся минутой idx (включительно), в часах. */
    fun rolling(idx: Int): Float {
        val hi = (idx + 1).coerceIn(0, snap.minuteMs.size)
        val lo = (hi - 1440).coerceAtLeast(0)
        return (pre[hi] - pre[lo]) / 3_600_000f
    }

    private fun activeMin(from: Int, toExcl: Int): Float {
        val a = from.coerceIn(0, snap.minuteMs.size)
        val b = toExcl.coerceIn(0, snap.minuteMs.size)
        return (pre[b] - pre[a]) / 60_000f
    }

    val nowIdx = snap.nowIdx
    val windowStart = nowIdx + 1 - rangeDays * 1440
    val periodMin = if (rangeDays <= 1) 60 else 240

    val price = rolling(nowIdx)
    val prev = rolling(nowIdx - 1440)
    val change = price - prev
    val changePct = if (prev > 0.01f) change / prev * 100f else 0f
    val todayHours = activeMin(snap.todayIdx, nowIdx + 1) / 60f

    val high24: Float
    val low24: Float

    init {
        var h = -1f; var l = Float.MAX_VALUE
        var i = nowIdx - 1439
        while (i <= nowIdx) { val v = rolling(i); if (v > h) h = v; if (v < l) l = v; i += 5 }
        val v = rolling(nowIdx); if (v > h) h = v; if (v < l) l = v
        high24 = h; low24 = l
    }

    val candles: List<Candle> = buildList {
        // Свечи выровнены по часам локального времени (индекс 0 — полночь).
        var cs = (windowStart / periodMin) * periodMin
        while (cs <= nowIdx) {
            val ce = minOf(cs + periodMin - 1, nowIdx)
            val from = maxOf(cs, windowStart)
            val o = rolling(from - 1)
            var h = o; var l = o
            for (i in from..ce) { val v = rolling(i); if (v > h) h = v; if (v < l) l = v }
            add(Candle(cs, o, h, l, rolling(ce), activeMin(from, ce + 1)))
            cs += periodMin
        }
    }

    /** Точки линии: (индекс минуты, цена) каждые 5 минут + текущая. */
    val line: List<Pair<Int, Float>> = buildList {
        var i = windowStart
        while (i < nowIdx) { add(i to rolling(i)); i += 5 }
        add(nowIdx to price)
    }

    fun timeOf(idx: Int): Long = snap.startMs + idx * 60_000L
}

object Fmt {
    fun hm(hours: Float): String {
        val m = (hours * 60).toInt().coerceAtLeast(0)
        return if (m >= 60) "${m / 60}h ${"%02d".format(m % 60)}m" else "${m}m"
    }

    fun hmMs(ms: Long) = hm(ms / 3_600_000f)

    fun change(m: Market): String {
        val arrow = if (m.change >= 0) "▲" else "▼"
        val sign = if (m.change >= 0) "+" else "−"
        val mins = kotlin.math.abs(m.change * 60).toInt()
        val pct = "%.1f".format(kotlin.math.abs(m.changePct))
        return "$arrow $sign${mins / 60}h${"%02d".format(mins % 60)} ($sign$pct%)"
    }

    fun stats(m: Market) =
        "TODAY ${hm(m.todayHours)} · H ${hm(m.high24)} · L ${hm(m.low24)}"

    /** Тикер-символ из названия: «Telegram» → TELEGR. */
    fun symbol(name: String) =
        name.uppercase().filter { it.isLetterOrDigit() }.take(6).ifEmpty { "???" }

    /** Строки «стакана»: SYMBOL  2h 10m  41%  ▲ */
    fun apps(snap: UsageSnapshot, rows: Int): String {
        val total = snap.appsToday.sumOf { it.second }.coerceAtLeast(1)
        return snap.appsToday.take(rows).joinToString("\n") { (name, ms) ->
            val y = snap.appsYesterday[name] ?: 0L
            val arrow = when {
                ms > y -> "▲"
                ms < y -> "▼"
                else -> "·"
            }
            val pct = (ms * 100 / total).toString() + "%"
            "${symbol(name).padEnd(7)}${hmMs(ms).padStart(7)}  ${pct.padStart(4)} $arrow"
        }.ifEmpty { "Нет данных за сегодня" }
    }
}
