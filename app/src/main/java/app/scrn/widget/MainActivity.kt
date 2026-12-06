package app.scrn.widget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.roundToInt

/** Экран приложения: выдача доступа, большой график и кнопка «добавить виджет». */
class MainActivity : Activity() {
    private lateinit var col: LinearLayout
    private val dp get() = resources.displayMetrics.density

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = (20 * dp).roundToInt()
            setPadding(p, p * 2, p, p)
        }
        setContentView(ScrollView(this).apply { setBackgroundColor(0xFF000000.toInt()); addView(col) })
    }

    override fun onResume() {
        super.onResume()
        render()
        ScrnWidget.requestUpdate(this)
    }

    private fun render() {
        col.removeAllViews()
        col.addView(text("● SCRN/24H · ЭКРАННОЕ ВРЕМЯ", 11f, 0xFF8C8C8C.toInt()))

        if (!UsageRepo.hasAccess(this)) {
            col.addView(text("Нужен доступ к статистике использования", 22f, bold = true).apply { pad(top = 16) })
            col.addView(text(
                "Android не даёт приложениям видеть экранное время без разрешения. " +
                    "Откройте настройки, найдите SCRN и включите «Доступ к истории использования».",
                14f, 0xFFBFBFBF.toInt(),
            ).apply { pad(top = 12) })
            col.addView(button("Открыть настройки") {
                val i = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
                    .setData(Uri.fromParts("package", packageName, null))
                try { startActivity(i) } catch (_: Exception) {
                    startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                }
            })
            return
        }

        val range = Prefs.rangeDays(this)
        val candles = Prefs.candles(this)
        val m = Market(UsageRepo.load(this, range), range)

        col.addView(text(Fmt.hm(m.price), 44f, bold = true).apply { pad(top = 8) })
        col.addView(text(Fmt.change(m), 14f))
        col.addView(text(Fmt.stats(m), 11f, 0xFF8C8C8C.toInt()).apply { pad(top = 4) })

        val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; pad(top = 16) }
        chips.addView(chip(if (range == 1) "1D" else "7D") { Prefs.toggleRange(this); onResume() })
        chips.addView(chip(if (candles) "CNDL" else "LINE") { Prefs.toggleMode(this); onResume() })
        col.addView(chips)

        val w = resources.displayMetrics.widthPixels - (40 * dp).roundToInt()
        val h = (260 * dp).roundToInt()
        col.addView(ImageView(this).apply {
            setImageBitmap(ChartRenderer.render(m, w, h, dp, candles))
            layoutParams = LinearLayout.LayoutParams(w, h).apply { topMargin = (12 * dp).roundToInt() }
        })

        col.addView(text("ТОП ПРИЛОЖЕНИЙ · СЕГОДНЯ", 11f, 0xFF8C8C8C.toInt()).apply { pad(top = 20) })
        col.addView(text(Fmt.apps(m.snap, 10), 13f, 0xFFD9D9D9.toInt()).apply { pad(top = 6) })

        val mgr = getSystemService(AppWidgetManager::class.java)!!
        if (mgr.isRequestPinAppWidgetSupported) {
            col.addView(button("Добавить виджет на экран") {
                mgr.requestPinAppWidget(ComponentName(this, ScrnWidget::class.java), null, null)
            })
        }
        col.addView(text(
            "Цена = экранное время за последние 24 часа. Свеча — как менялась эта цена за час (1D) " +
                "или 4 часа (7D): полая — рост, залитая — падение. Столбики снизу — объём, " +
                "сколько минут вы реально провели в телефоне за период.",
            12f, 0xFF737373.toInt(),
        ).apply { pad(top = 20) })
    }

    private fun View.pad(top: Int) {
        setPadding(paddingLeft, (top * dp).roundToInt(), paddingRight, paddingBottom)
    }

    private fun text(s: String, size: Float, color: Int = 0xFFFFFFFF.toInt(), bold: Boolean = false) =
        TextView(this).apply {
            text = s; textSize = size; setTextColor(color)
            typeface = Typeface.create(Typeface.MONOSPACE, if (bold) Typeface.BOLD else Typeface.NORMAL)
        }

    private fun chip(label: String, onClick: () -> Unit) = TextView(this).apply {
        text = label; textSize = 12f; setTextColor(0xFFFFFFFF.toInt()); typeface = Typeface.MONOSPACE
        val ph = (12 * dp).roundToInt(); val pv = (5 * dp).roundToInt()
        setPadding(ph, pv, ph, pv)
        background = GradientDrawable().apply {
            setStroke(dp.roundToInt(), 0xFF4D4D4D.toInt()); cornerRadius = 6 * dp
        }
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { marginEnd = (8 * dp).roundToInt() }
        setOnClickListener { onClick() }
    }

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label; isAllCaps = false; setTextColor(0xFF000000.toInt()); typeface = Typeface.MONOSPACE
        background = GradientDrawable().apply { setColor(0xFFFFFFFF.toInt()); cornerRadius = 10 * dp }
        gravity = Gravity.CENTER
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, (48 * dp).roundToInt(),
        ).apply { topMargin = (20 * dp).roundToInt() }
        setOnClickListener { onClick() }
    }
}
