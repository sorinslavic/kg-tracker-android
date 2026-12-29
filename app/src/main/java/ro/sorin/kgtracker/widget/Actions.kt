package ro.sorin.kgtracker.widget

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.state.PreferencesGlanceStateDefinition
import ro.sorin.kgtracker.MainActivity
import ro.sorin.kgtracker.data.Prefs
import ro.sorin.kgtracker.data.todayBucharest
import java.time.LocalDate

// Glance state keys. Writing these (with a fresh nonce) is what forces a
// recomposition with the new day + loading flag the instant a tap lands —
// v1.1 only mutated SharedPreferences and redrew after the network fetch,
// so taps showed no feedback and the redraw could be coalesced away until
// the next screen cycle.
val LoadingKey = booleanPreferencesKey("loading")
val SelectedKey = stringPreferencesKey("selected") // ISO date, or "today"
val NonceKey = longPreferencesKey("nonce")

private suspend fun pushState(
    context: Context,
    glanceId: GlanceId,
    selected: LocalDate?,
    loading: Boolean,
) {
    updateAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId) { prefs ->
        prefs.toMutablePreferences().apply {
            this[LoadingKey] = loading
            this[SelectedKey] = selected?.toString() ?: "today"
            this[NonceKey] = System.nanoTime()
        }
    }
    KgWidget().update(context, glanceId)
}

/**
 * Navigate/refresh with immediate feedback: state (target day + loading)
 * is pushed and redrawn BEFORE any network work, then the fetch runs and
 * the final state is pushed again.
 */
private val tapGeneration = java.util.concurrent.atomic.AtomicInteger(0)

private suspend fun goTo(context: Context, glanceId: GlanceId, target: LocalDate?) {
    val generation = tapGeneration.incrementAndGet()
    Prefs.setSelectedDate(context, target)
    Prefs.setLoading(context, true)
    pushState(context, glanceId, target, loading = true)
    try {
        Refresher.refresh(context, target)
    } finally {
        // Only the latest tap clears loading; earlier queued taps don't
        // stomp the loading state (or day) of a newer one.
        if (tapGeneration.get() == generation) {
            Prefs.setLoading(context, false)
            pushState(context, glanceId, Prefs.selectedDate(context), loading = false)
        }
    }
}

class PrevDayAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val (changed, target) = Nav.prev(Prefs.selectedDate(context), todayBucharest())
        if (changed) goTo(context, glanceId, target)
    }
}

class NextDayAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val (changed, target) = Nav.next(Prefs.selectedDate(context), todayBucharest())
        if (changed) goTo(context, glanceId, target)
    }
}

class RefreshAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        goTo(context, glanceId, Prefs.selectedDate(context))
    }
}

class OpenClaudeAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val url = Prefs.claudeUrl(context)
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }
}

class OpenAppAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }
}
