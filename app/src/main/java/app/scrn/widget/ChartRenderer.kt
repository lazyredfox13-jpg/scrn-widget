package app.scrn.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Чёрно-белый биржевой график: сетка, свечи/линия, объём, метка последней цены. */
object ChartRenderer {
    private const val WHITE = 0xFFFFFFFF.toInt()
    private const val BLACK = 0xFF000000.toInt()
    private const val GRID = 0xFF262626.toInt()
    private const val LABEL = 0xFF8C8C8C.toInt()
    private const val VOL = 0xFF333333.toInt()
    private const val VOL_UP = 0xFF595959.toInt()

    fun render(m: Market, widthPx: Int, heightPx: Int, density: Float, candles: Boolean): Bitmap {
        val w = widthPx.coerceAtLeast(50)
        val h = heightPx.coerceAtLeast(40)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val dp = density

        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.MONOSPACE; textSize = 9 * dp; color = LABEL
        }
        val axisW = text.measureText("00.0h") + 8 * dp
        val bottomH = 13 * dp
        val plot = RectF(0f, 4 * dp, w - axisW, h - bottomH)
        val volH = plot.height() * 0.18f
        val priceRect = RectF(plot.left, plot.top, plot.right, plot.bottom - volH - 4 * dp)

        // --- масштаб цены
        var lo = Float.MAX_VALUE; var hi = -1f
        if (candles) m.candles.forEach { lo = minOf(lo, it.l); hi = maxOf(hi, it.h) }
        else m.line.forEach { lo = minOf(lo, it.second); hi = maxOf(hi, it.second) }
        if (hi < 0) { lo = 0f; hi = 1f }
        val pad = maxOf((hi - lo) * 0.12f, 0.25f)
        lo = (lo - pad).coerceAtLeast(0f); hi += pad
        fun y(v: Float) = priceRect.bottom - (v - lo) / (hi - lo) * priceRect.height()

        val first = m.windowStart
        val last = m.nowIdx + 1
        val span = (m.rangeDays * 1440).toFloat()
        fun x(idx: Float) = plot.left + (idx - first) / span * plot.width()

        // --- сетка и шкала цены
        val grid = Paint().apply {
            color = GRID; strokeWidth = 1 * dp; style = Paint.Style.STROKE
            pathEffect = DashPathEffect(floatArrayOf(2 * dp, 3 * dp), 0f)
        }
        val steps = 4
        for (i in 0..steps) {
            val v = lo + (hi - lo) * i / steps
            val gy = y(v)
            c.drawLine(plot.left, gy, plot.right, gy, grid)
            c.drawText("%.1fh".format(v), plot.right + 6 * dp, gy + 3 * dp, text)
        }

        // --- шкала времени
        val fmt = if (m.rangeDays <= 1) SimpleDateFormat("HH:mm", Locale.getDefault())
        else SimpleDateFormat("EE", Locale.getDefault())
        val tickEvery = if (m.rangeDays <= 1) 360 else 1440
        var t = ((first / tickEvery) + 1) * tickEvery
        while (t < last) {
            val tx = x(t.toFloat())
            c.drawLine(tx, plot.top, tx, plot.bottom, grid)
            val label = fmt.format(Date(m.timeOf(t))).uppercase()
            val lw = text.measureText(label)
            if (tx - lw / 2 > 0 && tx + lw / 2 < plot.right) c.drawText(label, tx - lw / 2, h - 2 * dp, text)
            t += tickEvery
        }

        // --- объём
        val maxVol = m.periodMin.toFloat()
        val slot = m.periodMin / span * plot.width()
        val bodyW = maxOf(1.5f * dp, slot * 0.62f)
        val volPaint = Paint()
        m.candles.forEach { k ->
            val cx = x(k.startIdx + m.periodMin / 2f)
            val vh = k.volMin / maxVol * volH
            volPaint.color = if (k.up) VOL_UP else VOL
            c.drawRect(cx - bodyW / 2, plot.bottom - vh, cx + bodyW / 2, plot.bottom, volPaint)
        }

        // --- цена
        if (candles) {
            val wick = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = WHITE; strokeWidth = 1 * dp }
            val hollow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = WHITE; style = Paint.Style.STROKE; strokeWidth = 1.2f * dp
            }
            val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = WHITE }
            val bg = Paint().apply { color = BLACK }
            m.candles.forEach { k ->
                val cx = x(k.startIdx + m.periodMin / 2f)
                c.drawLine(cx, y(k.h), cx, y(k.l), wick)
                var top = y(maxOf(k.o, k.c)); var bot = y(minOf(k.o, k.c))
                if (bot - top < 1.5f * dp) { val mid = (top + bot) / 2; top = mid - 0.75f * dp; bot = mid + 0.75f * dp }
                val r = RectF(cx - bodyW / 2, top, cx + bodyW / 2, bot)
                if (k.up) { c.drawRect(r, bg); c.drawRect(r, hollow) } // рост — полая свеча
                else c.drawRect(r, fill)                                // падение — залитая
            }
        } else {
            val path = Path()
            m.line.forEachIndexed { i, (idx, v) ->
                if (i == 0) path.moveTo(x(idx.toFloat()), y(v)) else path.lineTo(x(idx.toFloat()), y(v))
            }
            val area = Path(path).apply {
                lineTo(x(m.nowIdx.toFloat()), priceRect.bottom)
                lineTo(x(m.line.first().first.toFloat()), priceRect.bottom)
                close()
            }
            c.drawPath(area, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(0f, priceRect.top, 0f, priceRect.bottom,
                    0x40FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
            })
            c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = WHITE; style = Paint.Style.STROKE; strokeWidth = 1.5f * dp
                strokeJoin = Paint.Join.ROUND
            })
            val px = x(m.nowIdx.toFloat()); val py = y(m.price)
            c.drawCircle(px, py, 5 * dp, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x40FFFFFF })
            c.drawCircle(px, py, 2.5f * dp, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = WHITE })
        }

        // --- линия и плашка последней цены
        val py = y(m.price)
        c.drawLine(plot.left, py, plot.right, py, Paint().apply {
            color = 0x99FFFFFF.toInt(); strokeWidth = 1 * dp; style = Paint.Style.STROKE
            pathEffect = DashPathEffect(floatArrayOf(4 * dp, 3 * dp), 0f)
        })
        val tag = "%.1fh".format(m.price)
        val tagPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); textSize = 9 * dp; color = BLACK
        }
        val tr = RectF(plot.right + 2 * dp, py - 7 * dp, w.toFloat(), py + 7 * dp)
        c.drawRoundRect(tr, 2 * dp, 2 * dp, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = WHITE })
        c.drawText(tag, tr.left + 4 * dp, py + 3 * dp, tagPaint)

        return bmp
    }
}
