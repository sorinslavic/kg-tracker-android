package ro.sorin.kgtracker

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ro.sorin.kgtracker.data.Prefs
import ro.sorin.kgtracker.data.calendarFromDump
import ro.sorin.kgtracker.data.fmtInt
import ro.sorin.kgtracker.data.parseDump
import ro.sorin.kgtracker.data.todayBucharest
import java.time.LocalDate
import java.time.YearMonth

/** Claude palettes, same variables as docs/index.html. */
private data class Palette(
    val bg: Color, val card: Color, val txt: Color, val mut: Color,
    val track: Color, val kg: Color, val ink: Color, val bun: Color,
)

private val Grafit = Palette(
    bg = Color(0xFF121212), card = Color(0xFF1D1D1F), txt = Color(0xFFFAFAFA),
    mut = Color(0xFFA1A1A6), track = Color(0xFF2D2D30), kg = Color(0xFFFFB03A),
    ink = Color(0xFF121212), bun = Color(0xFF6FDC8C),
)
private val Zapada = Palette(
    bg = Color(0xFFEDF2F9), card = Color(0xFFFFFFFF), txt = Color(0xFF152238),
    mut = Color(0xFF5F6F88), track = Color(0xFFDBE4F0), kg = Color(0xFF2F6FE0),
    ink = Color(0xFFFFFFFF), bun = Color(0xFF138A5A),
)

private val MONTHS_RO = listOf(
    "Ianuarie", "Februarie", "Martie", "Aprilie", "Mai", "Iunie",
    "Iulie", "August", "Septembrie", "Octombrie", "Noiembrie", "Decembrie",
)
private val DOW_RO = listOf("Lu", "Ma", "Mi", "Jo", "Vi", "Sâ", "Du")

/**
 * Calendar day picker (v2.9, Sorin approved the mockup 30 Dec):
 * month grid Lu..Du, kcal small under the day number from the cached
 * 45-day dump, green dot on activity days, today in --kg, selected
 * outlined. Days outside the dump window / future are dimmed and not
 * tappable; month navigation is limited to the dump range.
 */
@Composable
fun CalendarScreen(onPick: (LocalDate) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val pal = if (isSystemInDarkTheme()) Grafit else Zapada
    val today = remember { todayBucharest() }
    val selected = remember { Prefs.selectedDate(context) ?: today }
    val data = remember {
        calendarFromDump(Prefs.cachedDump(context)?.let { parseDump(it) }, today)
    }
    val minMonth = YearMonth.from(data.start)
    val maxMonth = YearMonth.from(data.end)
    var month by remember {
        mutableStateOf(YearMonth.from(selected).coerceIn(minMonth, maxMonth))
    }

    Column(
        Modifier.fillMaxSize().background(pal.bg).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "${MONTHS_RO[month.monthValue - 1]} ${month.year}",
                fontSize = 24.sp, fontWeight = FontWeight.Black, color = pal.txt,
                modifier = Modifier.weight(1f),
            )
            NavButton("‹", enabled = month > minMonth, pal = pal) {
                month = month.minusMonths(1)
            }
            Spacer(Modifier.size(8.dp))
            NavButton("›", enabled = month < maxMonth, pal = pal) {
                month = month.plusMonths(1)
            }
        }

        Row(Modifier.fillMaxWidth()) {
            for (dow in DOW_RO) {
                Text(
                    dow, color = pal.mut, fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // Grid: leading blanks so day 1 lands under its weekday (Lu first).
        val first = month.atDay(1)
        val lead = first.dayOfWeek.value - 1 // Mon=1 .. Sun=7
        val cells: List<LocalDate?> =
            List(lead) { null } + (1..month.lengthOfMonth()).map { month.atDay(it) }
        val rows = cells.chunked(7)
        for (row in rows) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (i in 0 until 7) {
                    val date = row.getOrNull(i)
                    Box(Modifier.weight(1f)) {
                        if (date != null) {
                            DayCell(
                                date = date,
                                kcal = data.days[date]?.kcal,
                                hasActivity = data.days[date]?.hasActivity == true,
                                inRange = date in data.start..data.end,
                                isToday = date == today,
                                isSelected = date == selected,
                                pal = pal,
                                onPick = onPick,
                            )
                        }
                    }
                }
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(pal.bun))
                Text("  zi cu activitate", color = pal.mut, fontSize = 13.sp)
            }
            Text("număr mic = kcal", color = pal.mut, fontSize = 13.sp)
            Text("azi = accent", color = pal.mut, fontSize = 13.sp)
        }
        if (data.days.isEmpty()) {
            Text(
                "Încă fără date în cache — deschide widgetul și apasă ↻.",
                color = pal.mut, fontSize = 13.sp,
            )
        }
        Spacer(Modifier.weight(1f))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                "Înapoi", color = pal.mut, fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(RoundedCornerShape(999.dp))
                    .clickable { onBack() }.padding(horizontal = 18.dp, vertical = 10.dp),
            )
            Text(
                "Azi", color = pal.ink, fontSize = 16.sp,
                fontWeight = FontWeight.Black,
                modifier = Modifier.clip(RoundedCornerShape(999.dp))
                    .background(pal.kg).clickable { onPick(today) }
                    .padding(horizontal = 22.dp, vertical = 10.dp),
            )
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun NavButton(label: String, enabled: Boolean, pal: Palette, onClick: () -> Unit) {
    Box(
        Modifier.size(42.dp).clip(CircleShape).background(pal.card)
            .border(2.dp, pal.track, CircleShape)
            .alpha(if (enabled) 1f else 0.3f)
            .clickable(enabled = enabled) { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = pal.txt, fontSize = 22.sp, fontWeight = FontWeight.Black)
    }
}

@Composable
private fun DayCell(
    date: LocalDate,
    kcal: Int?,
    hasActivity: Boolean,
    inRange: Boolean,
    isToday: Boolean,
    isSelected: Boolean,
    pal: Palette,
    onPick: (LocalDate) -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    val fg = if (isToday) pal.ink else pal.txt
    val sub = if (isToday) pal.ink else pal.mut
    Column(
        Modifier.fillMaxWidth().aspectRatio(0.8f).clip(shape)
            .background(if (isToday) pal.kg else pal.card)
            .then(
                if (isSelected && !isToday) Modifier.border(2.dp, pal.txt, shape)
                else Modifier
            )
            .alpha(if (inRange) 1f else 0.3f)
            .clickable(enabled = inRange) { onPick(date) }
            .padding(vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            "${date.dayOfMonth}", color = fg, fontSize = 17.sp,
            fontWeight = FontWeight.Bold, lineHeight = 18.sp,
        )
        Text(
            if (inRange) kcal?.let { fmtInt(it) } ?: "—" else "—",
            color = sub, fontSize = 10.sp, fontWeight = FontWeight.SemiBold,
            lineHeight = 12.sp,
        )
        Box(
            Modifier.size(6.dp).clip(CircleShape)
                .background(if (hasActivity) pal.bun else Color.Transparent)
        )
    }
}
