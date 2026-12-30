package ro.sorin.kgtracker.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import org.json.JSONObject

/**
 * Native-drawn dashboard bitmap, used ONLY if the HTML/WebView render
 * comes out black/unusable. Guarantees the widget always shows real
 * numbers on a themed background instead of a black box, whatever the
 * WebView does on a given device.
 */
object FallbackDashboard {
    fun draw(payloadJson: String, widthPx: Int, heightPx: Int, dark: Boolean): Bitmap {
        val payload = runCatching { JSONObject(payloadJson) }.getOrNull()
        val d = payload?.optJSONObject("dashboard")
        val error = payload?.optString("error")?.takeIf { it.isNotBlank() && it != "null" }
        val bmp = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.RGB_565)
        val c = Canvas(bmp)
        val bg = if (dark) Color.rgb(0x1d, 0x17, 0x12) else Color.rgb(0xff, 0xf6, 0xea)
        val card = if (dark) Color.rgb(0x26, 0x1e, 0x18) else Color.WHITE
        val text = if (dark) Color.rgb(0xf6, 0xec, 0xdd) else Color.rgb(0x22, 0x18, 0x12)
        val orange = Color.rgb(0xf0, 0x78, 0x1e)
        val green = Color.rgb(0x1d, 0x9e, 0x4b)
        c.drawColor(bg)
        val pad = widthPx * 0.04f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        fun cardRect(top: Float, h: Float) {
            paint.color = card
            c.drawRoundRect(RectF(pad, top, widthPx - pad, top + h), 28f, 28f, paint)
        }
        fun txt(s: String, x: Float, y: Float, size: Float, color: Int, bold: Boolean = false) {
            paint.color = color
            paint.textSize = size
            paint.isFakeBoldText = bold
            c.drawText(s, x, y, paint)
        }
        val u = heightPx / 100f
        txt("KG Tracker", pad * 1.6f, u * 6f, u * 3.4f, orange, bold = true)
        if (d == null) {
            txt(error ?: "Se încarcă…", pad * 1.6f, u * 14f, u * 3f, text)
            return bmp
        }
        val kg = d.optDouble("kg", Double.NaN)
        val kcal = d.optInt("kcal", 0)
        val tinta = d.optInt("tinta_kcal", 1770)
        val prot = d.optDouble("proteine", 0.0)
        cardRect(u * 9f, u * 16f)
        txt(if (kg.isNaN()) "— kg" else "${fmt(kg)} kg", pad * 1.8f, u * 20f, u * 6f, text, bold = true)
        cardRect(u * 27f, u * 34f)
        txt("$kcal kcal", pad * 1.8f, u * 40f, u * 7.5f, if (kcal > tinta) Color.RED else green, bold = true)
        txt(
            if (kcal > tinta) "+${kcal - tinta} peste" else "${tinta - kcal} rămase",
            pad * 1.8f, u * 47f, u * 3.4f, text,
        )
        // continuous bar 0..tinta
        val barL = pad * 1.8f; val barR = widthPx - pad * 1.8f; val barT = u * 51f
        paint.color = if (dark) Color.rgb(0x3a, 0x2f, 0x26) else Color.rgb(0xec, 0xe2, 0xd4)
        c.drawRect(barL, barT, barR, barT + u * 2.6f, paint)
        paint.color = orange
        val frac = (kcal.toFloat() / tinta).coerceIn(0f, 1f)
        c.drawRect(barL, barT, barL + (barR - barL) * frac, barT + u * 2.6f, paint)
        cardRect(u * 63f, u * 16f)
        txt("${fmt(prot)} / 200g proteine", pad * 1.8f, u * 74f, u * 4.2f, text, bold = true)
        txt("layout HTML indisponibil — mod de rezervă", pad * 1.8f, u * 93f, u * 2.6f, orange)
        return bmp
    }

    private fun fmt(x: Double): String {
        val s = if (x == x.toLong().toDouble()) x.toLong().toString()
        else String.format(java.util.Locale.US, "%.1f", x)
        return s.replace(".", ",")
    }
}
