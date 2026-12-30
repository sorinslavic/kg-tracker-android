package ro.sorin.kgtracker

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ro.sorin.kgtracker.data.Api
import ro.sorin.kgtracker.data.FetchResult
import ro.sorin.kgtracker.data.Prefs
import ro.sorin.kgtracker.data.Update
import ro.sorin.kgtracker.data.fmtInt
import ro.sorin.kgtracker.data.fmtKg
import ro.sorin.kgtracker.widget.KgWidgetReceiver
import ro.sorin.kgtracker.widget.Refresher

private val Orange = Color(0xFFEA580C)
private val OrangeLight = Color(0xFFFB923C)

class MainActivity : ComponentActivity() {

    companion object {
        /** Widget date tap: open straight into the calendar picker. */
        const val EXTRA_OPEN_CALENDAR = "open_calendar"
    }

    private var openCalendar by mutableStateOf(false)
    private var calendarFromWidget = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Refresher.schedulePeriodic(this)
        calendarFromWidget = intent?.getBooleanExtra(EXTRA_OPEN_CALENDAR, false) == true
        openCalendar = calendarFromWidget
        setContent {
            val dark = isSystemInDarkTheme()
            MaterialTheme(
                colorScheme = if (dark)
                    darkColorScheme(primary = OrangeLight, background = Color(0xFF1C1917))
                else
                    lightColorScheme(primary = Orange, background = Color(0xFFFFF7ED))
            ) {
                if (openCalendar) {
                    BackHandler { backFromCalendar() }
                    CalendarScreen(
                        onPick = { date ->
                            Refresher.selectDayAsync(this, date)
                            finish() // back to home screen, widget updated
                        },
                        onBack = { backFromCalendar() },
                    )
                } else {
                    SettingsScreen(onOpenCalendar = {
                        calendarFromWidget = false
                        openCalendar = true
                    })
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(EXTRA_OPEN_CALENDAR, false)) {
            calendarFromWidget = true
            openCalendar = true
        }
    }

    private fun backFromCalendar() {
        if (calendarFromWidget) finish() else openCalendar = false
    }
}

@Composable
private fun SettingsScreen(onOpenCalendar: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var key by remember { mutableStateOf(Prefs.publishableKey(context)) }
    var code by remember { mutableStateOf(Prefs.rpcCode(context)) }
    var claudeUrl by remember {
        mutableStateOf(Prefs.claudeUrl(context).takeUnless { it == "https://claude.ai" } ?: "")
    }
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var updateRelease by remember { mutableStateOf<Update.Release?>(null) }
    var updateNote by remember { mutableStateOf<String?>(null) }
    var updateBusy by remember { mutableStateOf(false) }

    fun runUpdateCheck(manual: Boolean) {
        if (updateBusy) return
        updateBusy = true
        if (manual) updateNote = "Se verifică…"
        scope.launch {
            val result = withContext(Dispatchers.IO) { Update.check(context) }
            updateBusy = false
            when (result) {
                is Update.CheckResult.Newer -> {
                    updateRelease = result.release
                    updateNote = null
                }
                Update.CheckResult.UpToDate -> {
                    updateRelease = null
                    if (manual) updateNote =
                        "Ești la zi (v${Update.installedVersion(context)})."
                }
                Update.CheckResult.NoRelease -> {
                    updateRelease = null
                    if (manual) updateNote =
                        "Nicio versiune publică pe GitHub încă."
                }
                is Update.CheckResult.Failed -> {
                    if (manual) updateNote = result.messageRo
                }
            }
        }
    }

    // Automatic check on open, throttled to once per 6h; silent unless newer.
    LaunchedEffect(Unit) {
        if (Update.autoCheckDue(context)) runUpdateCheck(manual = false)
    }

    Column(
        modifier = Modifier.fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(MaterialTheme.colorScheme.background, MaterialTheme.colorScheme.surface)
                )
            )
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Spacer(Modifier.height(12.dp))
        Text("KG Tracker", fontSize = 34.sp, fontWeight = FontWeight.Bold, color = Orange)
        Text(
            "Widget interactiv cu datele tale din Supabase: kg, kcal, proteine, somn, activitate.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Card(
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        ) {
            Column(
                Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Conectare Supabase", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                OutlinedTextField(
                    value = key, onValueChange = { key = it },
                    label = { Text("Cheie publishable") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = code, onValueChange = { code = it },
                    label = { Text("Cod RPC") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = claudeUrl, onValueChange = { claudeUrl = it },
                    label = { Text("Link conversație Claude (opțional)") },
                    placeholder = { Text("https://claude.ai") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "Cheia și codul rămân doar pe telefon, criptate. Nu folosi cheia secretă (sb_secret_…).",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(
                    enabled = !busy,
                    colors = ButtonDefaults.buttonColors(containerColor = Orange),
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    onClick = {
                        when {
                            key.isBlank() || code.isBlank() ->
                                status = "Completează cheia și codul."
                            key.trim().startsWith("sb_secret_") ->
                                status = "Asta e cheia secretă — nu o folosi. Pune cheia publishable."
                            else -> {
                                busy = true
                                status = "Se testează conexiunea…"
                                Prefs.saveCredentials(context, key, code, claudeUrl)
                                scope.launch {
                                    val result = withContext(Dispatchers.IO) {
                                        Api.fetch(context, null)
                                    }
                                    busy = false
                                    status = when (result) {
                                        is FetchResult.Ok -> {
                                            Prefs.saveCache(
                                                context, result.json, result.dashboard.azi
                                            )
                                            Refresher.refresh(context, null)
                                            "Merge ✓  ${result.dashboard.kg?.let { fmtKg(it) + " kg" } ?: ""}" +
                                                " · ${fmtInt(result.dashboard.kcal)} kcal azi"
                                        }
                                        is FetchResult.Err -> result.messageRo
                                    }
                                }
                            }
                        }
                    },
                ) { Text("Salvează și testează", fontWeight = FontWeight.Bold) }
                status?.let {
                    Text(
                        it,
                        color = if (it.startsWith("Merge")) Color(0xFF16A34A)
                        else MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }

        Card(
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        ) {
            Column(
                Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Widget pe home screen", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Text(
                    "Butoanele ‹ › schimbă ziua, tap pe dată deschide calendarul, " +
                        "↻ reîmprospătează imediat, ✳ deschide Claude. " +
                        "Se actualizează singur la ~30 de minute.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    onClick = {
                        val manager = AppWidgetManager.getInstance(context)
                        val provider = ComponentName(context, KgWidgetReceiver::class.java)
                        status = if (manager.isRequestPinAppWidgetSupported) {
                            manager.requestPinAppWidget(provider, null, null)
                            "Confirmă adăugarea widgetului."
                        } else {
                            "Ține apăsat pe home screen → Widgeturi → KG Tracker."
                        }
                    },
                ) { Text("Adaugă widgetul") }
                OutlinedButton(
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    onClick = onOpenCalendar,
                ) { Text("Calendar — alege ziua") }
                var renderStatus by remember { mutableStateOf(Prefs.renderStatus(context)) }
                Text(
                    "Stare randare widget: " + (renderStatus ?: "încă nicio randare"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 13.sp,
                )
                OutlinedButton(
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    onClick = {
                        scope.launch {
                            Refresher.renderAll(context, loading = true)
                            Refresher.refresh(context, Prefs.selectedDate(context))
                            renderStatus = Prefs.renderStatus(context)
                        }
                    },
                ) { Text("Re-randează widgetul acum") }
            }
        }

        Card(
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        ) {
            Column(
                Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Actualizări", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Text(
                    "Versiunea instalată: v${Update.installedVersion(context)}. " +
                        "Verific automat la deschidere (cel mult o dată la 6 ore) " +
                        "dacă a apărut o versiune nouă pe GitHub.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                updateRelease?.let { release ->
                    Button(
                        enabled = !updateBusy,
                        colors = ButtonDefaults.buttonColors(containerColor = Orange),
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                        onClick = {
                            if (!Update.canInstall(context)) {
                                updateNote = "Permite instalarea din KG Tracker, " +
                                    "apoi apasă din nou butonul."
                                context.startActivity(Update.installPermissionIntent(context))
                            } else {
                                updateBusy = true
                                updateNote = "Se descarcă v${release.version}…"
                                scope.launch {
                                    val intent = runCatching {
                                        withContext(Dispatchers.IO) {
                                            Update.downloadAndInstallIntent(context, release)
                                        }
                                    }
                                    updateBusy = false
                                    intent.onSuccess {
                                        updateNote = "Confirmă instalarea — " +
                                            "datele și widgetul rămân."
                                        context.startActivity(it)
                                    }.onFailure {
                                        updateNote = "Descărcare eșuată: ${it.message}"
                                    }
                                }
                            }
                        },
                    ) {
                        Text(
                            "Versiune nouă v${release.version} — Descarcă și instalează",
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
                OutlinedButton(
                    enabled = !updateBusy,
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    onClick = { runUpdateCheck(manual = true) },
                ) { Text("Verifică update") }
                updateNote?.let {
                    Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}
