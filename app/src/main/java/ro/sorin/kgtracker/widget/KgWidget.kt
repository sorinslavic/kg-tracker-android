package ro.sorin.kgtracker.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.ImageProvider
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
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import ro.sorin.kgtracker.R
import ro.sorin.kgtracker.data.Dashboard
import ro.sorin.kgtracker.data.Prefs
import ro.sorin.kgtracker.data.deduplicatedIcons
import ro.sorin.kgtracker.data.fmtDay
import ro.sorin.kgtracker.data.fmtDelta
import ro.sorin.kgtracker.data.fmtGeneratLa
import ro.sorin.kgtracker.data.fmtInt
import ro.sorin.kgtracker.data.fmtKg
import ro.sorin.kgtracker.data.fmtSleep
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
private val Circle = ColorProvider(Color(0xFFFFEDD5), Color(0xFF292524))

// Meal segment shades, darkest to lightest orange.
private val MealShades = listOf(
    ColorProvider(Color(0xFF9A3412), Color(0xFFC2410C)),
    ColorProvider(Color(0xFFEA580C), Color(0xFFF97316)),
    ColorProvider(Color(0xFFF59E0B), Color(0xFFFBBF24)),
    ColorProvider(Color(0xFFFDBA74), Color(0xFFFED7AA)),
)

/**
 * Typography / geometry scaled to the widget box, so a tall widget gets
 * bigger content instead of dead gaps between cards (v1.0 problem).
 */
private data class Metrics(
    val header: TextUnit,
    val pill: TextUnit,
    val kg: TextUnit,
    val delta: TextUnit,
    val kcal: TextUnit,
    val kcalSide: TextUnit,
    val meal: TextUnit,
    val barH: Dp,
    val prot: TextUnit,
    val sleep: TextUnit,
    val circle: Dp,
    val icon: TextUnit,
    val iconDouble: TextUnit,
    val weekday: TextUnit,
    val sectionPadH: Dp,
    val sectionPadV: Dp,
    val gap: Dp,
)

private fun metricsFor(size: DpSize): Metrics {
    val h = size.height.value
    // Scale 0 at ~300dp tall (medium) to 1 at ~600dp (Sorin's tall widget).
    val t = ((h - 300f) / 300f).coerceIn(0f, 1f)
    fun sp(base: Float, extra: Float) = (base + extra * t).sp
    fun dp(base: Float, extra: Float) = (base + extra * t).dp
    // Activity circles must also fit the width: 7 columns.
    val circleByWidth = ((size.width.value - 32f - 28f) / 7f - 6f).dp
    val circle = minOf(dp(38f, 18f), circleByWidth).coerceAtLeast(30.dp)
    return Metrics(
        header = sp(16f, 3f),
        pill = sp(15f, 3f),
        kg = sp(36f, 22f),
        delta = sp(12f, 4f),
        kcal = sp(26f, 16f),
        kcalSide = sp(13f, 4f),
        meal = sp(12f, 4f),
        barH = dp(14f, 10f),
        prot = sp(20f, 10f),
        sleep = sp(15f, 6f),
        circle = circle,
        icon = sp(16f, 8f),
        iconDouble = sp(12f, 5f),
        weekday = sp(11f, 3f),
        sectionPadH = dp(14f, 6f),
        sectionPadV = dp(10f, 8f),
        gap = dp(8f, 4f),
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

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val selected = Prefs.selectedDate(context)
        val effective = selected ?: todayBucharest()
        // Fetch inline when the cache does not match the day being shown
        // (first run, day navigation, or midnight rollover).
        if (Prefs.isConfigured(context) && Prefs.cachedForDate(context) != effective) {
            Refresher.refresh(context, selected)
        }
        val dashboard = Prefs.cachedJson(context)?.let { parseDashboard(it) }
        val configured = Prefs.isConfigured(context)
        val stale = Prefs.isStale(context)
        val error = Prefs.lastError(context)
        provideContent {
            WidgetBody(dashboard, selected, configured, stale, error)
        }
    }
}

@Composable
private fun PillButton(
    label: String,
    m: Metrics,
    enabled: Boolean = true,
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
private fun Header(selected: LocalDate?, dashboard: Dashboard?, stale: Boolean, m: Metrics) {
    val shown = selected ?: todayBucharest()
    val isToday = selected == null
    Row(
        modifier = GlanceModifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PillButton("‹", m, onClick = actionRunCallback<PrevDayAction>())
        Spacer(GlanceModifier.width(8.dp))
        Column(modifier = GlanceModifier.defaultWeight()) {
            Text(
                (if (isToday) "Azi · " else "") + fmtDay(shown),
                style = TextStyle(color = Ink, fontSize = m.header, fontWeight = FontWeight.Bold),
            )
            val time = fmtGeneratLa(dashboard?.generatLa)
            if (time != null) {
                Text(
                    "↻ $time" + if (stale) " · date vechi" else "",
                    style = TextStyle(
                        color = if (stale) Red else Muted, fontSize = 11.sp,
                    ),
                )
            }
        }
        PillButton("›", m, enabled = !isToday, onClick = actionRunCallback<NextDayAction>())
        Spacer(GlanceModifier.width(6.dp))
        PillButton("↻", m, onClick = actionRunCallback<RefreshAction>())
        Spacer(GlanceModifier.width(6.dp))
        PillButton("✳", m, onClick = actionRunCallback<OpenClaudeAction>())
    }
}

/**
 * A card that stretches: the caller gives it a weight in the outer column and
 * the content distributes inside via weighted spacers, so the tall widget is
 * filled by the cards themselves, not by gaps between them.
 */
@Composable
private fun Section(
    m: Metrics,
    modifier: GlanceModifier = GlanceModifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(Card).cornerRadius(20.dp)
            .padding(horizontal = m.sectionPadH, vertical = m.sectionPadV),
    ) { content() }
}

@Composable
private fun DeltaLine(label: String, delta: Double?, m: Metrics) {
    if (delta == null) return
    val color = when {
        delta < -0.004 -> Green
        delta > 0.004 -> Red
        else -> Muted
    }
    Row {
        Text("$label ", style = TextStyle(color = Muted, fontSize = m.delta))
        Text(
            fmtDelta(delta),
            style = TextStyle(color = color, fontSize = m.delta, fontWeight = FontWeight.Bold),
        )
    }
}

@Composable
private fun SegmentedBar(dashboard: Dashboard, availableWidth: Dp, m: Metrics) {
    val order = listOf("mic_dejun", "pranz", "gustari", "cina")
    val meals = order.map { name -> dashboard.mese.firstOrNull { it.masa == name } }
    val total = maxOf(dashboard.tintaKcal, dashboard.kcal, 1)
    val gap = 3.dp
    val barWidth = availableWidth - gap * 4
    Row(modifier = GlanceModifier.fillMaxWidth().height(m.barH)) {
        meals.forEachIndexed { i, meal ->
            val kcal = meal?.kcal ?: 0
            if (kcal > 0) {
                val w = (barWidth.value * kcal / total).dp
                Box(
                    GlanceModifier.width(maxOf(w, 6.dp)).height(m.barH)
                        .background(MealShades[i]).cornerRadius(m.barH / 2)
                ) {}
                Spacer(GlanceModifier.width(gap))
            }
        }
        val remaining = total - dashboard.kcal
        if (remaining > 0) {
            val w = (barWidth.value * remaining / total).dp
            Box(
                GlanceModifier.width(maxOf(w, 6.dp)).height(m.barH)
                    .background(Track).cornerRadius(m.barH / 2)
            ) {}
        }
    }
    Spacer(GlanceModifier.height(8.dp))
    val labels = listOf("MD", "PR", "GU", "CI")
    Row(modifier = GlanceModifier.fillMaxWidth()) {
        meals.forEachIndexed { i, meal ->
            val logged = meal?.logata == true
            Text(
                "${labels[i]} ${if (logged) "✓" else "·"} ${if (logged) fmtInt(meal!!.kcal) else "—"}",
                modifier = GlanceModifier.defaultWeight(),
                style = TextStyle(
                    color = if (logged) Ink else Muted,
                    fontSize = m.meal,
                    fontWeight = if (logged) FontWeight.Bold else FontWeight.Normal,
                    textAlign = TextAlign.Center,
                ),
            )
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
        GlanceModifier.fillMaxWidth().height(height)
            .background(Track).cornerRadius(height / 2)
    ) {
        if (clamped > 0f) {
            Box(
                GlanceModifier.width(maxOf((availableWidth.value * clamped).dp, height))
                    .height(height)
                    .background(color).cornerRadius(height / 2)
            ) {}
        }
    }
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
                    ),
                )
                Spacer(GlanceModifier.height(5.dp))
                // Orange ring for today: outer disc + inset inner disc.
                Box(
                    modifier = GlanceModifier.size(m.circle)
                        .background(if (isToday) Orange else Circle).cornerRadius(999.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = GlanceModifier.size(if (isToday) m.circle - 4.dp else m.circle)
                            .background(Circle).cornerRadius(999.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            if (icons.isEmpty()) "·" else icons.joinToString(""),
                            style = TextStyle(
                                color = Muted,
                                fontSize = if (icons.size > 1) m.iconDouble else m.icon,
                                textAlign = TextAlign.Center,
                            ),
                        )
                    }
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
) {
    val size = LocalSize.current
    val m = metricsFor(size)
    val innerWidth = size.width - 16.dp * 2 - m.sectionPadH * 2
    Column(
        modifier = GlanceModifier.fillMaxSize()
            .background(ImageProvider(R.drawable.bg_widget))
            .padding(16.dp),
    ) {
        Header(selected, dashboard, stale, m)
        if (!configured || dashboard == null) {
            Spacer(GlanceModifier.defaultWeight())
            Column(
                modifier = GlanceModifier.fillMaxWidth()
                    .clickable(actionRunCallback<OpenAppAction>()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    "KG Tracker",
                    style = TextStyle(color = Orange, fontSize = 22.sp, fontWeight = FontWeight.Bold),
                )
                Spacer(GlanceModifier.height(6.dp))
                Text(
                    error ?: "Apasă pentru a introduce cheia și codul.",
                    style = TextStyle(color = Muted, fontSize = 13.sp, textAlign = TextAlign.Center),
                )
            }
            Spacer(GlanceModifier.defaultWeight())
            return@Column
        }

        Spacer(GlanceModifier.height(m.gap + 2.dp))

        // --- kg (weighted card: content centred in the stretched card) ---
        Section(m, GlanceModifier.defaultWeight()) {
            Spacer(GlanceModifier.defaultWeight())
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(modifier = GlanceModifier.defaultWeight()) {
                    Text(
                        dashboard.kg?.let { fmtKg(it) } ?: "—",
                        style = TextStyle(
                            color = Ink,
                            fontSize = m.kg,
                            fontWeight = FontWeight.Bold,
                        ),
                    )
                    Spacer(GlanceModifier.width(5.dp))
                    Text(
                        "kg",
                        style = TextStyle(color = Muted, fontSize = 17.sp),
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    DeltaLine("7z", dashboard.trend7Delta, m)
                    DeltaLine("ieri", dashboard.difIeri, m)
                    DeltaLine("30z", dashboard.dif30, m)
                }
            }
            Spacer(GlanceModifier.defaultWeight())
        }

        Spacer(GlanceModifier.height(m.gap))

        // --- kcal ---
        Section(m, GlanceModifier.defaultWeight()) {
            val over = dashboard.kcal > dashboard.tintaKcal
            Spacer(GlanceModifier.defaultWeight())
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(modifier = GlanceModifier.defaultWeight()) {
                    Text(
                        fmtInt(dashboard.kcal),
                        style = TextStyle(
                            color = if (over) Red else Green,
                            fontSize = m.kcal,
                            fontWeight = FontWeight.Bold,
                        ),
                    )
                    Text(
                        " / ${fmtInt(dashboard.tintaKcal)} kcal",
                        style = TextStyle(color = Muted, fontSize = 14.sp),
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
            Spacer(GlanceModifier.height(10.dp))
            SegmentedBar(dashboard, innerWidth, m)
            Spacer(GlanceModifier.defaultWeight())
        }

        Spacer(GlanceModifier.height(m.gap))

        // --- protein + sleep ---
        Section(m, GlanceModifier.defaultWeight()) {
            val protOk = dashboard.proteine >= dashboard.tintaProt
            Spacer(GlanceModifier.defaultWeight())
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(modifier = GlanceModifier.defaultWeight()) {
                    Text(
                        fmtKg(dashboard.proteine),
                        style = TextStyle(
                            color = if (protOk) Green else Orange,
                            fontSize = m.prot, fontWeight = FontWeight.Bold,
                        ),
                    )
                    Text(
                        " / ${dashboard.tintaProt} g",
                        style = TextStyle(color = Muted, fontSize = 13.sp),
                    )
                }
                Text(
                    if (protOk) "✓" else "${fmtKg(dashboard.tintaProt - dashboard.proteine)} g rămase",
                    style = TextStyle(
                        color = if (protOk) Green else Orange,
                        fontSize = m.kcalSide, fontWeight = FontWeight.Bold,
                    ),
                )
            }
            Spacer(GlanceModifier.height(8.dp))
            ProgressBar(
                (dashboard.proteine / dashboard.tintaProt).toFloat(),
                if (protOk) Green else Orange,
                innerWidth,
                height = m.barH * 2 / 3,
            )
            Spacer(GlanceModifier.defaultWeight())
            Row(modifier = GlanceModifier.fillMaxWidth()) {
                Text(
                    "🌙 ${fmtSleep(dashboard.somnAziMin)}",
                    modifier = GlanceModifier.defaultWeight(),
                    style = TextStyle(color = Ink, fontSize = m.sleep, fontWeight = FontWeight.Bold),
                )
                Text(
                    "media 7z ${fmtSleep(dashboard.somnMedia7Min)}",
                    style = TextStyle(color = Muted, fontSize = 12.sp),
                )
            }
            Spacer(GlanceModifier.defaultWeight())
        }

        Spacer(GlanceModifier.height(m.gap))

        // --- activity ---
        Section(m, GlanceModifier.defaultWeight()) {
            Spacer(GlanceModifier.defaultWeight())
            ActivityBand(dashboard, m)
            Spacer(GlanceModifier.defaultWeight())
        }
    }
}
