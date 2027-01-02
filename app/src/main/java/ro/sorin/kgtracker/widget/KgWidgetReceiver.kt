package ro.sorin.kgtracker.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Bundle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import ro.sorin.kgtracker.data.Prefs

/**
 * Plain AppWidgetProvider (v2.0). The widget surface is a bitmap rendered
 * from the hosted HTML page; taps arrive as broadcast actions from the
 * invisible zones in widget_layout.xml.
 */
class KgWidgetReceiver : AppWidgetProvider() {

    companion object {
        const val ACTION_PREV = "ro.sorin.kgtracker.PREV"
        const val ACTION_NEXT = "ro.sorin.kgtracker.NEXT"
        const val ACTION_REFRESH = "ro.sorin.kgtracker.REFRESH"
        const val ACTION_RANGE = "ro.sorin.kgtracker.RANGE"
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }

    override fun onEnabled(context: Context) {
        Refresher.schedulePeriodic(context)
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        Refresher.schedulePeriodic(context)
        // Placeholder first, synchronously: the widget must add even if
        // rendering/network/credentials all fail afterwards.
        Refresher.showPlaceholder(context)
        val pending = goAsync()
        scope.launch {
            try {
                // Show cached state immediately, then fetch fresh data+HTML.
                Refresher.renderAll(context, loading = Prefs.isLoading(context))
                Refresher.refresh(context, Prefs.selectedDate(context))
            } finally {
                pending.finish()
            }
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        // Resize: re-render the page at the new pixel size.
        val pending = goAsync()
        scope.launch {
            try {
                Refresher.renderAll(context, loading = Prefs.isLoading(context))
            } finally {
                pending.finish()
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val action = intent.action ?: return
        if (action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            // APK just updated: old RemoteViews parcel + new resource IDs
            // = dead/misrouted buttons until a full re-prime. Do it now.
            Refresher.schedulePeriodic(context)
            HtmlSource.clearCache(context) // v2.14: stale page must not override bundled
            val pending = goAsync()
            scope.launch {
                try {
                    Refresher.renderAll(context, loading = false, source = "update")
                    Refresher.refresh(context, Prefs.selectedDate(context), source = "update")
                } finally { pending.finish() }
            }
            return
        }
        if (action !in setOf(ACTION_PREV, ACTION_NEXT, ACTION_REFRESH, ACTION_RANGE)) return
        // Instant, synchronous tap feedback BEFORE any coroutine/render:
        // animated indeterminate bar over the current picture.
        Refresher.showLoading(context)
        val pending = goAsync()
        scope.launch {
            try {
                when (action) {
                    ACTION_PREV -> Refresher.navigate(context, forward = false)
                    ACTION_NEXT -> Refresher.navigate(context, forward = true)
                    ACTION_REFRESH -> Refresher.manualRefresh(context)
                    ACTION_RANGE -> Refresher.cycleRange(context)
                }
            } finally {
                pending.finish()
            }
        }
    }
}
