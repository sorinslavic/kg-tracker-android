package ro.sorin.kgtracker.widget

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ColumnScope
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.state.GlanceStateDefinition
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import ro.sorin.kgtracker.R
import ro.sorin.kgtracker.data.Dashboard
import ro.sorin.kgtracker.data.Prefs
import ro.sorin.kgtracker.data.chartFractions
import ro.sorin.kgtracker.data.deduplicatedIcons
import ro.sorin.kgtracker.data.fmtDay
import ro.sorin.kgtracker.data.fmtDelta
import ro.sorin.kgtracker.data.fmtGeneratLa
import ro.sorin.kgtracker.data.fmtInt
import ro.sorin.kgtracker.data.fmtKg
import ro.sorin.kgtracker.data.fmtSleepHalf
import ro.sorin.kgtracker.data.fmtWeekday
import ro.sorin.kgtracker.data.parseDashboard
import ro.sorin.kgtracker.data.todayBucharest
import java.time.LocalDate

// Strict 3-colour semantics: orange primary, green in-limit, red over-limit.
private val Orange = ColorProvider(Color(0xFFEA580C), Color(0xFFFB923C))
private val Green = ColorProvider(Color(0xFF16A34A), Color(0xFF4ADE80))
private val Red = ColorProvider(Color(0xFFDC2626), Color(0xFFF87171))
private val Ink = ColorProvider(Color(0xFF1C1917), Color(0xFFF5F5F4))
private val Muted = ColorProvider(Color(0xFF78716C), Color(0xFFA8A29E))
private val Card = ColorProvider(Color(0xB3FFFFFF), Color(0x33FFFFFF))
private val Pill = ColorProvider(Color(0xFFFFEDD5), Color(0xFF44403C))
private val Track = ColorProvider(Color(0xFFE7E5E4), Color(0xFF44403C))

private val MealShades = listOf(
    ColorProvider(Color(0xFF9A3412), Color(0xFFC2410C)),
    ColorProvider(Color(0xFFEA580C), Color(0xFFF97316)),
    ColorProvider(Color(0xFFF59E0B), Color(0xFFFBBF24)),
    ColorProvider(Color(0xFFFDBA74), Color(0xFFFED7AA)),
)

/**
 * Approved sketch (Sorin, 29 Dec): kg 1/6 first row, kcal 1/2 hero with
 * continuous 0→target bar, protein|sleep 1/6 50/50, activities 1/6.
 * Smaller fonts than v1.1; heights computed from the actual widget box.
 */
private data class Metrics(
    val header: TextUnit, val pill: TextUnit,
    val kg: TextUnit, val delta: TextUnit,
    val kcal: TextUnit, val kcalSide: TextUnit, val meal: TextUnit, val barH: Dp,
    val prot: TextUnit, val sleep: TextUnit,
    val icon: TextUnit, val iconDouble: TextUnit, val weekday: TextUnit,
    val padH: Dp, val padV: Dp, val gap: Dp,
    val kgH: Dp, val kcalH: Dp, val protSleepH: Dp, val actH: Dp, val chartH: Dp,
)

private fun metricsFor(size: DpSize): Metrics {
    val h = size.height.value
    val t = ((h - 300f) / 300f).coerceIn(0f, 1f)
    fun sp(base: Float, extra: Float) = (base + extra * t).sp
    fun dp(base: Float, extra: Float) = (base + extra * t).dp
    // Header (~56dp) + outer padding (32) + 3 gaps.
    val gap = dp(6f, 2f)
    val avail = (h - 24f - 56f - gap.value * 3).coerceAtLeast(160f)
    val kgH = (avail / 6f).dp
    return Metrics(
        header = sp(14f, 2f), pill = sp(13f, 2f),
        kg = sp(20f, 5f), delta = sp(11f, 2f),
        kcal = sp(26f, 9f), kcalSide = sp(12f, 2.5f), meal = sp(10.5f, 2f),
        barH = dp(16f, 7f),
        prot = sp(15f, 3.5f), sleep = sp(15f, 3.5f),
        icon = sp(12f, 2.5f), iconDouble = sp(9.5f, 2f), weekday = sp(8.5f, 1f),
        padH = dp(8f, 2f), padV = dp(7f, 3f), gap = gap,
        kgH = kgH,
        kcalH = (avail / 2f).dp,
        protSleepH = (avail / 6f).dp,
        actH = (avail / 6f).dp,
        chartH = (kgH.value - 36f).dp.coerceAtLeast(22.dp),
    )
}

class KgWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = KgWidget()
    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        Refresher.schedulePeriodic(context)
    }
}

class KgWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Responsive(
        setOf(
            DpSize(250.dp, 180.dp),
            DpSize(320.dp, 320.dp),
            DpSize(360.dp, 480.dp),
            DpSize(360.dp, 600.dp),
        )
    )

    // Real Glance state: nav/refresh taps write selected day + loading +
    // nonce here and redraw immediately (see Actions.kt).
    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val selected = Prefs.selectedDate(context)
        val effective = Nav.effective(selected, todayBucharest())
        val loading = Prefs.isLoading(context)
        // Inline fetch only when nothing is in flight (first run / rollover);
        // during a tap the action fetches and pushes state itself, so this
        // pass must render the loading frame instantly instead of blocking.
        if (!loading && Prefs.isConfigured(context) &&
            Prefs.cachedJsonFor(context, effective) == null
        ) {
            Refresher.refresh(context, selected)
        }
        val dashboard = Prefs.cachedJsonFor(context, effective)?.let { parseDashboard(it) }
        val configured = Prefs.isConfigured(context)
        val stale = Prefs.isStale(context)
        val error = Prefs.lastError(context)
        provideContent {
            // Reading Glance state here ties recomposition to tap writes.
            val state = currentState<Preferences>()
            val stateLoading = state[LoadingKey] ?: loading
            val stateSelected = when (val s = state[SelectedKey]) {
                null -> selected
                "today" -> null
                else -> runCatching { LocalDate.parse(s) }.getOrDefault(selected)
            }
            @Suppress("UNUSED_EXPRESSION") state[NonceKey]
            WidgetBody(dashboard, stateSelected, configured, stale, error, stateLoading)
        }
    }
}

@Composable
private fun PillButton(
    label: String, m: Metrics, enabled: Boolean = true,
    onClick: androidx.glance.action.Action,
) {
    Box(
        modifier = GlanceModifier
            .background(Pill).cornerRadius(999.dp)
            .clickable(onClick)
            .padding(horizontal = 13.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = TextStyle(
                color = if (enabled) Orange else Muted,
                fontSize = m.pill, fontWeight = FontWeight.Bold,
            ),
        )
    }
}

@Composable
private fun Header(
    selected: LocalDate?, dashboard: Dashboard?, stale: Boolean, loading: Boolean, m: Metrics,
) {
    val shown = Nav.effective(selected, todayBucharest())
    val isToday = selected == null
    Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        PillButton("‹", m, onClick = actionRunCallback<PrevDayAction>())
        Spacer(GlanceModifier.width(8.dp))
        Column(modifier = GlanceModifier.defaultWeight()) {
            Text(
                (if (isToday) "Azi · " else "") + fmtDay(shown),
                style = TextStyle(color = Ink, fontSize = m.header, fontWeight = FontWeight.Bold),
            )
            if (loading) {
                Text(
                    "se încarcă…",
                    style = TextStyle(color = Orange, fontSize = 11.sp, fontWeight = FontWeight.Bold),
                )
            } else {
                val time = fmtGeneratLa(dashboard?.generatLa)
                if (time != null) {
                    Text(
                        "↻ $time" + if (stale) " · date vechi" else "",
                        style = TextStyle(color = if (stale) Red else Muted, fontSize = 11.sp),
                    )
                }
            }
        }
        PillButton("›", m, enabled = !isToday, onClick = actionRunCallback<NextDayAction>())
        Spacer(GlanceModifier.width(6.dp))
        PillButton("↻", m, onClick = actionRunCallback<RefreshAction>())
        Spacer(GlanceModifier.width(6.dp))
        PillButton("✳", m, onClick = actionRunCallback<OpenClaudeAction>())
    }
}

@Composable
private fun Section(
    m: Metrics,
    modifier: GlanceModifier = GlanceModifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .background(Card).cornerRadius(20.dp)
            .padding(horizontal = m.padH, vertical = m.padV),
    ) { content() }
}

@Composable
private fun DeltaInline(label: String, delta: Double?, m: Metrics) {
    val color = when {
        delta == null -> Muted
        delta < -0.004 -> Green
        delta > 0.004 -> Red
        else -> Muted
    }
    Row {
        Text("$label ", style = TextStyle(color = Muted, fontSize = m.delta))
        Text(
            delta?.let { fmtDelta(it) } ?: "—",
            style = TextStyle(color = color, fontSize = m.delta, fontWeight = FontWeight.Bold),
        )
    }
}

/** 7-day kg line chart rendered to a bitmap (Glance has no Canvas). */
private fun kgChartBitmap(
    context: Context, kgs: List<Double>, widthDp: Float, heightDp: Float,
): Bitmap? {
    if (kgs.size < 2) return null
    val density = context.resources.displayMetrics.density
    val w = (widthDp * density).toInt().coerceAtLeast(50)
    val h = (heightDp * density).toInt().coerceAtLeast(30)
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val night = (context.resources.configuration.uiMode and
        Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    val down = kgs.last() <= kgs.first()
    val lineColor = when {
        down && night -> 0xFF4ADE80.toInt()
        down -> 0xFF16A34A.toInt()
        night -> 0xFFF87171.toInt()
        else -> 0xFFDC2626.toInt()
    }
    val mutedColor = if (night) 0xFFA8A29E.toInt() else 0xFF78716C.toInt()
    val fractions = chartFractions(kgs)
    val labelW = 2f * density
    val padTop = 8f * density
    val padBottom = 8f * density
    val plotW = w - labelW - 6f * density
    val plotH = h - padTop - padBottom
    fun x(i: Int) = labelW + plotW * i / (kgs.size - 1)
    fun y(i: Int) = padTop + plotH * (1f - fractions[i])

    // Area fill under the line.
    val area = Path().apply {
        moveTo(x(0), y(0))
        for (i in 1 until kgs.size) lineTo(x(i), y(i))
        lineTo(x(kgs.size - 1), h - padBottom)
        lineTo(x(0), h - padBottom)
        close()
    }
    canvas.drawPath(area, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = lineColor; alpha = 36; style = Paint.Style.FILL
    })
    val line = Path().apply {
        moveTo(x(0), y(0))
        for (i in 1 until kgs.size) lineTo(x(i), y(i))
    }
    canvas.drawPath(line, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = lineColor; style = Paint.Style.STROKE
        strokeWidth = 2.5f * density; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND
    })
    val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = lineColor; style = Paint.Style.FILL }
    for (i in kgs.indices) {
        canvas.drawCircle(x(i), y(i), (if (i == kgs.size - 1) 4f else 2.6f) * density, dot)
    }
    @Suppress("UNUSED_EXPRESSION") mutedColor
    return bmp
}

/** Continuous 0→target bar: segments touch, square inner edges. */
private fun mealBarBitmap(
    context: Context, dashboard: Dashboard, widthDp: Float, heightDp: Float,
): Bitmap {
    val density = context.resources.displayMetrics.density
    val w = (widthDp * density).toInt().coerceAtLeast(50)
    val h = (heightDp * density).toInt().coerceAtLeast(8)
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val night = (context.resources.configuration.uiMode and
        Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    val shades = if (night) listOf(0xFFC2410C, 0xFFF97316, 0xFFFBBF24, 0xFFFED7AA)
        else listOf(0xFF9A3412, 0xFFEA580C, 0xFFF59E0B, 0xFFFDBA74)
    val track = if (night) 0xFF44403C else 0xFFE7E5E4
    val order = listOf("mic_dejun", "pranz", "gustari", "cina")
    val total = maxOf(dashboard.tintaKcal, dashboard.kcal, 1).toFloat()
    // Clip to outer rounded rect (3dp); segments inside are plain rects.
    val clip = Path().apply {
        addRoundRect(0f, 0f, w.toFloat(), h.toFloat(), 3f * density, 3f * density, Path.Direction.CW)
    }
    canvas.clipPath(clip)
    canvas.drawColor(track.toInt())
    var x = 0f
    order.forEachIndexed { i, name ->
        val kcal = dashboard.mese.firstOrNull { it.masa == name }?.kcal ?: 0
        if (kcal > 0) {
            val segW = w * kcal / total
            canvas.drawRect(x, 0f, x + segW, h.toFloat(),
                Paint().apply { color = shades[i].toInt() })
            x += segW
        }
    }
    return bmp
}

@Composable
private fun ColumnScope.SegmentedBar(dashboard: Dashboard, availableWidth: Dp, m: Metrics) {
    val order = listOf("mic_dejun", "pranz", "gustari", "cina")
    val meals = order.map { name -> dashboard.mese.firstOrNull { it.masa == name } }
    Image(
        provider = ImageProvider(
            mealBarBitmap(LocalContext.current, dashboard, availableWidth.value, m.barH.value)
        ),
        contentDescription = "kcal pe mese",
        modifier = GlanceModifier.width(availableWidth).height(m.barH),
    )
    Spacer(GlanceModifier.height(3.dp))
    // Scale 0 / half / target under the bar.
    Row(modifier = GlanceModifier.fillMaxWidth()) {
        Text("0", style = TextStyle(color = Muted, fontSize = 9.sp),
            modifier = GlanceModifier.defaultWeight())
        Text(fmtInt(dashboard.tintaKcal / 2), style = TextStyle(color = Muted, fontSize = 9.sp, textAlign = TextAlign.Center),
            modifier = GlanceModifier.defaultWeight())
        Text(fmtInt(dashboard.tintaKcal), style = TextStyle(color = Muted, fontSize = 9.sp, textAlign = TextAlign.End),
            modifier = GlanceModifier.defaultWeight())
    }
    Spacer(GlanceModifier.defaultWeight())
    // Meals 2x2 filling the section (Sorin, 29 Dec): Mic dejun/Prânz,
    // Gustare/Cină — dot matching bar segment, ✓ + kcal or empty state.
    val names = listOf("Mic dejun", "Prânz", "Gustare", "Cină")
    for (rowIdx in 0..1) {
        if (rowIdx > 0) Spacer(GlanceModifier.defaultWeight())
        Row(modifier = GlanceModifier.fillMaxWidth()) {
            for (colIdx in 0..1) {
                val i = rowIdx * 2 + colIdx
                val meal = meals[i]
                val logged = meal?.logata == true
                Row(
                    modifier = GlanceModifier.defaultWeight(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        GlanceModifier.size(9.dp)
                            .background(if (logged) MealShades[i] else Track)
                    ) {}
                    Spacer(GlanceModifier.width(6.dp))
                    Column {
                        Text(
                            names[i],
                            style = TextStyle(color = Muted, fontSize = m.meal),
                        )
                        Text(
                            if (logged) fmtInt(meal!!.kcal) else "0",
                            style = TextStyle(
                                color = if (logged) Ink else Muted,
                                fontSize = (m.meal.value + 4).sp,
                                fontWeight = FontWeight.Bold,
                            ),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ProgressBar(
    fraction: Float,
    color: androidx.glance.unit.ColorProvider,
    availableWidth: Dp,
    height: Dp,
) {
    val clamped = fraction.coerceIn(0f, 1f)
    Box(
        GlanceModifier.fillMaxWidth().height(height).background(Track)
    ) {
        if (clamped > 0f) {
            Box(
                GlanceModifier.width((availableWidth.value * clamped).dp)
                    .height(height).background(color)
            ) {}
        }
    }
}

/**
 * Activities: NO boxes/chips/frames (Sorin, 29 Dec) — just small day
 * labels and icons under them on the card, like an empty table with no
 * visible cells. No activity = completely empty. Two icons fit per day.
 * Today: orange bold day label only.
 */

/**
 * Two activities same day: ONE cell split 50/50 on the diagonal "/"
 * (Sorin, 29 Dec) — half of each emoji, clipped to opposite triangles,
 * same cell size as a single icon. Rendered bitmap; Glance text can't.
 */
private fun splitIconBitmap(context: Context, a: String, b: String, sizeDp: Float): Bitmap {
    val density = context.resources.displayMetrics.density
    val px = (sizeDp * density).toInt().coerceAtLeast(24)
    val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = px * 0.92f
        textAlign = Paint.Align.CENTER
    }
    val baseline = px / 2f - (paint.descent() + paint.ascent()) / 2f
    // Top-left triangle: first icon. Bottom-right: second. "/" diagonal.
    canvas.save()
    canvas.clipPath(Path().apply {
        moveTo(0f, 0f); lineTo(px.toFloat(), 0f); lineTo(0f, px.toFloat()); close()
    })
    canvas.drawText(a, px / 2f, baseline, paint)
    canvas.restore()
    canvas.save()
    canvas.clipPath(Path().apply {
        moveTo(px.toFloat(), 0f); lineTo(px.toFloat(), px.toFloat()); lineTo(0f, px.toFloat()); close()
    })
    canvas.drawText(b, px / 2f, baseline, paint)
    canvas.restore()
    // Visible diagonal separator between the two halves.
    val night = (context.resources.configuration.uiMode and
        Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    canvas.drawLine(px.toFloat(), 0f, 0f, px.toFloat(), Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (night) 0xFF171310.toInt() else 0xFFFFFFFF.toInt()
        strokeWidth = 2.5f * density
        strokeCap = Paint.Cap.ROUND
    })
    return bmp
}

@Composable
private fun ActivityBand(dashboard: Dashboard, m: Metrics) {
    if (dashboard.activitati7.isEmpty()) return
    val today = todayBucharest()
    Row(modifier = GlanceModifier.fillMaxWidth()) {
        dashboard.activitati7.forEach { day ->
            val icons = deduplicatedIcons(day.tipuri)
            val isToday = day.data == today
            Column(
                modifier = GlanceModifier.defaultWeight(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    fmtWeekday(day.data).take(2),
                    style = TextStyle(
                        color = if (isToday) Orange else Muted,
                        fontSize = m.weekday,
                        fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                        textAlign = TextAlign.Center,
                    ),
                )
                Spacer(GlanceModifier.height(3.dp))
                if (icons.isEmpty()) {
                    // Completely empty: reserve the icon line height only.
                    Spacer(GlanceModifier.height((m.icon.value + 6).dp))
                } else if (icons.size == 1) {
                    Text(
                        icons[0],
                        style = TextStyle(fontSize = m.icon, textAlign = TextAlign.Center),
                    )
                } else {
                    // Diagonal 50/50 split, same cell size as single icon.
                    val cell = (m.icon.value + 6).dp
                    Image(
                        provider = ImageProvider(
                            splitIconBitmap(LocalContext.current, icons[0], icons[1], cell.value)
                        ),
                        contentDescription = icons.joinToString(" "),
                        modifier = GlanceModifier.size(cell),
                    )
                }
            }
        }
    }
}

@Composable
private fun WidgetBody(
    dashboard: Dashboard?,
    selected: LocalDate?,
    configured: Boolean,
    stale: Boolean,
    error: String?,
    loading: Boolean,
) {
    val size = LocalSize.current
    val m = metricsFor(size)
    val innerWidth = size.width - 8.dp * 2 - m.padH * 2
    Column(
        modifier = GlanceModifier.fillMaxSize()
            .background(ImageProvider(R.drawable.bg_widget))
            .padding(horizontal = 8.dp, vertical = 12.dp),
    ) {
        Header(selected, dashboard, stale, loading, m)
        if (loading) {
            Spacer(GlanceModifier.height(6.dp))
            Box(
                GlanceModifier.fillMaxWidth().height(3.dp)
                    .background(Orange).cornerRadius(999.dp)
            ) {}
        }
        if (!configured || dashboard == null) {
            Spacer(GlanceModifier.defaultWeight())
            Column(
                modifier = GlanceModifier.fillMaxWidth()
                    .clickable(actionRunCallback<OpenAppAction>()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    if (loading) "…" else "KG Tracker",
                    style = TextStyle(color = Orange, fontSize = 26.sp, fontWeight = FontWeight.Bold),
                )
                Spacer(GlanceModifier.height(6.dp))
                Text(
                    if (loading) "se încarcă ziua…"
                    else error ?: "Apasă pentru a introduce cheia și codul.",
                    style = TextStyle(color = Muted, fontSize = 13.sp, textAlign = TextAlign.Center),
                )
            }
            Spacer(GlanceModifier.defaultWeight())
            return@Column
        }

        Spacer(GlanceModifier.height(m.gap + 2.dp))

        // --- Row 1: kg, 1/6 — kg top-left, chart top-right, deltas row below ---
        Column(
            modifier = GlanceModifier.fillMaxWidth().height(m.kgH)
                .background(Card).cornerRadius(20.dp)
                .padding(horizontal = m.padH, vertical = 4.dp),
        ) {
            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Row(
                    modifier = GlanceModifier.defaultWeight(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        dashboard.kg?.let { fmtKg(it) } ?: "—",
                        style = TextStyle(color = Ink, fontSize = m.kg, fontWeight = FontWeight.Bold),
                    )
                    Spacer(GlanceModifier.width(4.dp))
                    Text("kg", style = TextStyle(color = Muted, fontSize = 12.sp))
                }
                val chartW = innerWidth * 0.46f
                val chart = kgChartBitmap(
                    LocalContext.current,
                    dashboard.trend7.map { it.kg },
                    chartW.value, m.chartH.value,
                )
                if (chart != null) {
                    Image(
                        provider = ImageProvider(chart),
                        contentDescription = "trend kg 7 zile",
                        modifier = GlanceModifier.width(chartW).height(m.chartH),
                    )
                }
            }
            Spacer(GlanceModifier.defaultWeight())
            // One clear deltas row: 1d / 7d / 30d, spread, readable.
            Row(modifier = GlanceModifier.fillMaxWidth()) {
                listOf(
                    "1d" to dashboard.difIeri,
                    "7d" to dashboard.trend7Delta,
                    "30d" to dashboard.dif30,
                ).forEach { (label, delta) ->
                    Box(
                        modifier = GlanceModifier.defaultWeight(),
                        contentAlignment = Alignment.Center,
                    ) {
                        DeltaInline(label, delta, m)
                    }
                }
            }
        }

        Spacer(GlanceModifier.height(m.gap))

        // --- Row 2: kcal, 1/2 — hero, continuous bar + scale + legend ---
        Section(m, GlanceModifier.fillMaxWidth().height(m.kcalH)) {
            val over = dashboard.kcal > dashboard.tintaKcal
            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Row(modifier = GlanceModifier.defaultWeight()) {
                    Text(
                        fmtInt(dashboard.kcal),
                        style = TextStyle(
                            color = if (over) Red else Green,
                            fontSize = m.kcal, fontWeight = FontWeight.Bold,
                        ),
                    )
                    Text(
                        " kcal",
                        style = TextStyle(color = Muted, fontSize = 12.sp),
                    )
                }
                Text(
                    if (over) "+${fmtInt(dashboard.kcal - dashboard.tintaKcal)} peste"
                    else "${fmtInt(dashboard.tintaKcal - dashboard.kcal)} rămase",
                    style = TextStyle(
                        color = if (over) Red else Green,
                        fontSize = m.kcalSide, fontWeight = FontWeight.Bold,
                    ),
                )
            }
            Spacer(GlanceModifier.height(8.dp))
            SegmentedBar(dashboard, innerWidth, m)
        }

        Spacer(GlanceModifier.height(m.gap))

        // --- Row 3: protein | sleep, 1/6, 50/50 ---
        Row(modifier = GlanceModifier.fillMaxWidth().height(m.protSleepH)) {
            val protOk = dashboard.proteine >= dashboard.tintaProt
            val halfInner = (size.width - 16.dp - m.gap) / 2 - m.padH * 2
            // Protein (Sorin, 29 Dec): above bar left=current coloured,
            // right=remaining grey; under bar just "200 g". Nothing else.
            Section(m, GlanceModifier.defaultWeight().height(m.protSleepH)) {
                Spacer(GlanceModifier.defaultWeight())
                Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        fmtKg(dashboard.proteine),
                        style = TextStyle(
                            color = if (protOk) Green else Orange,
                            fontSize = m.prot, fontWeight = FontWeight.Bold,
                        ),
                        modifier = GlanceModifier.defaultWeight(),
                    )
                    Text(
                        if (protOk) "✓" else fmtKg(dashboard.tintaProt - dashboard.proteine),
                        style = TextStyle(color = Muted, fontSize = 11.sp),
                    )
                }
                Spacer(GlanceModifier.height(5.dp))
                ProgressBar(
                    (dashboard.proteine / dashboard.tintaProt).toFloat(),
                    if (protOk) Green else Orange,
                    halfInner,
                    height = 6.dp,
                )
                Spacer(GlanceModifier.height(4.dp))
                Text(
                    "${dashboard.tintaProt}g proteine",
                    style = TextStyle(color = Muted, fontSize = 11.sp),
                )
                Spacer(GlanceModifier.defaultWeight())
            }
            Spacer(GlanceModifier.width(m.gap))
            // Sleep: same clean structure — duration prominent, media grey.
            Section(m, GlanceModifier.defaultWeight().height(m.protSleepH)) {
                Spacer(GlanceModifier.defaultWeight())
                Text(
                    "🌙 ${fmtSleepHalf(dashboard.somnAziMin)}",
                    style = TextStyle(color = Ink, fontSize = m.sleep, fontWeight = FontWeight.Bold),
                )
                Spacer(GlanceModifier.height(9.dp))
                Text(
                    "media ${fmtSleepHalf(dashboard.somnMedia7Min)}",
                    style = TextStyle(color = Muted, fontSize = 11.sp),
                )
                Spacer(GlanceModifier.defaultWeight())
            }
        }

        Spacer(GlanceModifier.height(m.gap))

        // --- Row 4: activities 7 days, 1/6, small square chips ---
        Section(m, GlanceModifier.fillMaxWidth().height(m.actH)) {
            Spacer(GlanceModifier.defaultWeight())
            ActivityBand(dashboard, m)
            Spacer(GlanceModifier.defaultWeight())
        }
    }
}
