package ro.sorin.kgtracker.widget

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.action.ActionCallback
import ro.sorin.kgtracker.MainActivity
import ro.sorin.kgtracker.data.Prefs
import ro.sorin.kgtracker.data.todayBucharest

class PrevDayAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val current = Prefs.selectedDate(context) ?: todayBucharest()
        val target = current.minusDays(1)
        Prefs.setSelectedDate(context, target)
        Refresher.refresh(context, target)
    }
}

class NextDayAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val selected = Prefs.selectedDate(context) ?: return // already today
        val target = selected.plusDays(1)
        if (target >= todayBucharest()) {
            Prefs.setSelectedDate(context, null) // back to following today
            Refresher.refresh(context, null)
        } else {
            Prefs.setSelectedDate(context, target)
            Refresher.refresh(context, target)
        }
    }
}

class RefreshAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        Refresher.refresh(context, Prefs.selectedDate(context))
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
