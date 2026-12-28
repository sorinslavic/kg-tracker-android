package ro.sorin.kgtracker.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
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

class KgWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = KgWidget()
    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        Refresher.schedulePeriodic(context)
    }
}

class KgWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Responsive(
        setOf(DpSize(250.dp, 180.dp), DpSize(320.dp, 320.dp), DpSize(360.dp, 480.dp))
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
private fun PillButton(label: String, enabled: Boolean = true, onClick: androidx.glance.action.Action) {
    Box(
        modifier = GlanceModifier
            .background(Pill).cornerRadius(999.dp)
            .clickable(onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = TextStyle(
                color = if (enabled) Orange else Muted,
                fontSize = 15.sp, fontWeight = FontWeight.Bold,
            ),
        )
    }
}

@Composable
private fun Header(selected: LocalDate?, dashboard: Dashboard?, stale: Boolean) {
    val shown = selected ?: todayBucharest()
    val isToday = selected == null
    Row(
        modifier = GlanceModifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PillButton("‹", onClick = actionRunCallback<PrevDayAction>())
        Spacer(GlanceModifier.width(8.dp))
        Column(modifier = GlanceModifier.defaultWeight()) {
            Text(
                (if (isToday) "Azi · " else "") + fmtDay(shown),
                style = TextStyle(color = Ink, fontSize = 16.sp, fontWeight = FontWeight.Bold),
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
        PillButton("›", enabled = !isToday, onClick = actionRunCallback<NextDayAction>())
        Spacer(GlanceModifier.width(6.dp))
        PillButton("↻", onClick = actionRunCallback<RefreshAction>())
        Spacer(GlanceModifier.width(6.dp))
        PillButton("✳", onClick = actionRunCallback<OpenClaudeAction>())
    }
}

@Composable
private fun Section(modifier: GlanceModifier = GlanceModifier, content: @Composable () -> Unit) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(Card).cornerRadius(20.dp)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) { content() }
}

@Composable
private fun DeltaLine(label: String, delta: Double?) {
    if (delta == null) return
    val color = when {
        delta < -0.004 -> Green
        delta > 0.004 -> Red
        else -> Muted
    }
    Row {
        Text("$label ", style = TextStyle(color = Muted, fontSize = 12.sp))
        Text(
            fmtDelta(delta),
            style = TextStyle(color = color, fontSize = 12.sp, fontWeight = FontWeight.Bold),
        )
    }
}

@Composable
private fun SegmentedBar(dashboard: Dashboard, availableWidth: Dp) {
    val order = listOf("mic_dejun", "pranz", "gustari", "cina")
    val meals = order.map { name -> dashboard.mese.firstOrNull { it.masa == name } }
    val total = maxOf(dashboard.tintaKcal, dashboard.kcal, 1)
    val gap = 3.dp
    val barWidth = availableWidth - gap * 4
    Row(modifier = GlanceModifier.fillMaxWidth().height(14.dp)) {
        meals.forEachIndexed { i, meal ->
            val kcal = meal?.kcal ?: 0
            if (kcal > 0) {
                val w = (barWidth.value * kcal / total).dp
                Box(
                    GlanceModifier.width(maxOf(w, 6.dp)).height(14.dp)
                        .background(MealShades[i]).cornerRadius(7.dp)
                ) {}
                Spacer(GlanceModifier.width(gap))
            }
        }
        val remaining = total - dashboard.kcal
        if (remaining > 0) {
            val w = (barWidth.value * remaining / total).dp
            Box(
                GlanceModifier.width(maxOf(w, 6.dp)).height(14.dp)
                    .background(Track).cornerRadius(7.dp)
            ) {}
        }
    }
    Spacer(GlanceModifier.height(6.dp))
    val labels = listOf("MD", "PR", "GU", "CI")
    Row(modifier = GlanceModifier.fillMaxWidth()) {
        meals.forEachIndexed { i, meal ->
            val logged = meal?.logata == true
            Text(
                "${labels[i]} ${if (logged) "✓" else "·"} ${if (logged) fmtInt(meal!!.kcal) else "—"}",
                modifier = GlanceModifier.defaultWeight(),
                style = TextStyle(
                    color = if (logged) Ink else Muted,
                    fontSize = 12.sp,
                    fontWeight = if (logged) FontWeight.Bold else FontWeight.Normal,
                    textAlign = TextAlign.Center,
                ),
            )
        }
    }
}

@Composable
private fun ProgressBar(fraction: Float, color: androidx.glance.unit.ColorProvider, availableWidth: Dp) {
    val clamped = fraction.coerceIn(0f, 1f)
    Box(
        GlanceModifier.fillMaxWidth().height(8.dp)
            .background(Track).cornerRadius(4.dp)
    ) {
        if (clamped > 0f) {
            Box(
                GlanceModifier.width(maxOf((availableWidth.value * clamped).dp, 8.dp))
                    .height(8.dp)
                    .background(color).cornerRadius(4.dp)
            ) {}
        }
    }
}

@Composable
private fun ActivityBand(dashboard: Dashboard) {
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
                        fontSize = 11.sp,
                        fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                    ),
                )
                Spacer(GlanceModifier.height(4.dp))
                // Orange ring for today: outer disc + inset inner disc.
                Box(
                    modifier = GlanceModifier.size(38.dp)
                        .background(if (isToday) Orange else Circle).cornerRadius(999.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = GlanceModifier.size(if (isToday) 34.dp else 38.dp)
                            .background(Circle).cornerRadius(999.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            if (icons.isEmpty()) "·" else icons.joinToString(""),
                            style = TextStyle(
                                color = Muted,
                                fontSize = if (icons.size > 1) 12.sp else 16.sp,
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
    val tall = size.height >= 380.dp
    val innerWidth = size.width - 16.dp * 2 - 14.dp * 2 // outer + section padding
    Column(
        modifier = GlanceModifier.fillMaxSize()
            .background(ImageProvider(R.drawable.bg_widget))
            .padding(16.dp),
    ) {
        Header(selected, dashboard, stale)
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

        Spacer(GlanceModifier.height(12.dp))

        // --- kg ---
        Section {
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(modifier = GlanceModifier.defaultWeight()) {
                    Text(
                        dashboard.kg?.let { fmtKg(it) } ?: "—",
                        style = TextStyle(
                            color = Ink,
                            fontSize = if (tall) 46.sp else 36.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                    )
                    Spacer(GlanceModifier.width(4.dp))
                    Text(
                        "kg",
                        style = TextStyle(color = Muted, fontSize = 16.sp),
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    DeltaLine("7z", dashboard.trend7Delta)
                    DeltaLine("ieri", dashboard.difIeri)
                    DeltaLine("30z", dashboard.dif30)
                }
            }
        }

        Spacer(GlanceModifier.defaultWeight())

        // --- kcal ---
        Section {
            val over = dashboard.kcal > dashboard.tintaKcal
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(modifier = GlanceModifier.defaultWeight()) {
                    Text(
                        fmtInt(dashboard.kcal),
                        style = TextStyle(
                            color = if (over) Red else Green,
                            fontSize = if (tall) 32.sp else 26.sp,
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
                        fontSize = 13.sp, fontWeight = FontWeight.Bold,
                    ),
                )
            }
            Spacer(GlanceModifier.height(8.dp))
            SegmentedBar(dashboard, innerWidth)
        }

        Spacer(GlanceModifier.defaultWeight())

        // --- protein + sleep ---
        Section {
            val protOk = dashboard.proteine >= dashboard.tintaProt
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(modifier = GlanceModifier.defaultWeight()) {
                    Text(
                        fmtKg(dashboard.proteine),
                        style = TextStyle(
                            color = if (protOk) Green else Orange,
                            fontSize = 20.sp, fontWeight = FontWeight.Bold,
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
                        fontSize = 13.sp, fontWeight = FontWeight.Bold,
                    ),
                )
            }
            Spacer(GlanceModifier.height(6.dp))
            ProgressBar(
                (dashboard.proteine / dashboard.tintaProt).toFloat(),
                if (protOk) Green else Orange,
                innerWidth,
            )
            Spacer(GlanceModifier.height(10.dp))
            Row(modifier = GlanceModifier.fillMaxWidth()) {
                Text(
                    "🌙 ${fmtSleep(dashboard.somnAziMin)}",
                    modifier = GlanceModifier.defaultWeight(),
                    style = TextStyle(color = Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold),
                )
                Text(
                    "media 7z ${fmtSleep(dashboard.somnMedia7Min)}",
                    style = TextStyle(color = Muted, fontSize = 12.sp),
                )
            }
        }

        Spacer(GlanceModifier.defaultWeight())

        // --- activity ---
        Section { ActivityBand(dashboard) }
    }
}
