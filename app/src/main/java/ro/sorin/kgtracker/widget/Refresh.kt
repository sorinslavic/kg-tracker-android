package ro.sorin.kgtracker.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.widget.RemoteViews
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import ro.sorin.kgtracker.MainActivity
import ro.sorin.kgtracker.R
import ro.sorin.kgtracker.data.Api
import ro.sorin.kgtracker.data.FetchResult
import ro.sorin.kgtracker.data.Prefs
import ro.sorin.kgtracker.data.buildRenderPayload
import ro.sorin.kgtracker.data.todayBucharest
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * v2.0: the widget is a RemoteViews bitmap rendered from the hosted HTML
 * page (docs/index.html on GitHub Pages) + invisible tap zones.
 * Plain AppWidgetProvider instead of Glance: Glance cannot host a WebView,
 * and a bitmap + zones is all this design needs.
 */
object Refresher {
    private val fetchMutex = Mutex()
    private val generation = AtomicInteger(0)

    fun widgetIds(context: Context): IntArray =
        AppWidgetManager.getInstance(context).getAppWidgetIds(
            ComponentName(context, KgWidgetReceiver::class.java)
        )

    private fun isDark(context: Context): Boolean =
        (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

    private val sliceIds = intArrayOf(
        R.id.slice_0, R.id.slice_1, R.id.slice_2, R.id.slice_3, R.id.slice_4,
        R.id.slice_5, R.id.slice_6, R.id.slice_7, R.id.slice_8, R.id.slice_9,
    )

    /**
     * Render plan for a widget from its options: near real pixel size for
     * sharpness (v2.4), sliced so each Binder transaction stays small.
     * See [BitmapBudget] for the math.
     */
    fun bitmapPlan(context: Context, options: Bundle?): BitmapBudget.Plan {
        val density = context.resources.displayMetrics.density
        var wDp = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0) ?: 0
        var hDp = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0) ?: 0
        if (wDp <= 0) wDp = 360
        if (hDp <= 0) hDp = 560
        return BitmapBudget.plan((wDp * density).toInt(), (hDp * density).toInt())
    }

    /**
     * Sets a placeholder RemoteViews (no bitmap) on every widget NOW,
     * synchronously. Called first in onUpdate so the widget always adds
     * successfully, even offline / unconfigured / WebView broken; the
     * rendered bitmap replaces it when ready.
     */
    fun showPlaceholder(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        for (id in widgetIds(context)) {
            runCatching {
                manager.updateAppWidget(id, buildRemoteViews(context, id).apply {
                    // Bright placeholder text only; no bitmap can cover it.
                    for (sid in sliceIds) setViewVisibility(sid, android.view.View.GONE)
                    setViewVisibility(R.id.widget_placeholder, android.view.View.VISIBLE)
                })
            }
        }
    }

    private fun currentPayload(context: Context, loading: Boolean, error: String?): String {
        val today = todayBucharest()
        val selected = Nav.effective(Prefs.selectedDate(context), today)
        val json = Prefs.cachedJsonFor(context, selected)
        val err = error ?: when {
            json != null -> null
            !Prefs.isConfigured(context) -> "Deschide aplicația și introdu cheia + codul."
            loading -> null
            else -> Prefs.lastError(context)
        }
        return buildRenderPayload(
            dashboardJson = json,
            selectedDate = selected,
            today = today,
            darkTheme = isDark(context),
            loading = loading,
            stale = Prefs.isStale(context) && json != null,
            error = err,
        )
    }

    /** Renders every widget instance with current cache/state. */
    suspend fun renderAll(context: Context, loading: Boolean, error: String? = null) {
        val ids = widgetIds(context)
        if (ids.isEmpty()) return
        val html = HtmlSource.local(context)
        val payload = currentPayload(context, loading, error)
        val manager = AppWidgetManager.getInstance(context)
        for (id in ids) {
            val plan = bitmapPlan(context, manager.getAppWidgetOptions(id))
            val (w, h) = plan.width to plan.height
            val dark = isDark(context)
            val result = Renderer.render(context, html, payload, w, h, dark)
            val bitmap = if (result.usable) {
                Prefs.setRenderStatus(
                    context,
                    "OK · HTML ${w}x$h · ${plan.slices} felii · ready=${result.readyFired} · " +
                        "negru=${(result.blackRatio * 100).toInt()}%",
                )
                result.bitmap!!
            } else {
                // NEVER send a black bitmap: native-drawn dashboard instead.
                Prefs.setRenderStatus(
                    context,
                    "REZERVĂ nativă · ${w}x$h · ${plan.slices} felii · ready=${result.readyFired} · " +
                        "negru=${(result.blackRatio * 100).toInt()}% · ${result.error ?: ""}",
                )
                FallbackDashboard.draw(payload, w, h, dark)
            }
            val delivery = deliverSliced(context, manager, id, bitmap, plan.slices)
            val sent = delivery.isSuccess
            // Delivery result into the diagnostic line: rendering OK but a
            // black widget means delivery/display failed, and that must be
            // visible instead of swallowed by runCatching.
            Prefs.setRenderStatus(
                context,
                (Prefs.renderStatus(context)?.substringAfter(" · ") ?: "randare") +
                    " · livrare=" + (if (sent) "OK" else
                        "EȘEC ${delivery.exceptionOrNull()?.javaClass?.simpleName}") +
                    " · widgeturi=${ids.size} id=$id",
            )
            if (!sent) {
                // Last resort: one small bitmap in slice_0 (old v2.1 size),
                // still better than a black box.
                val small = android.graphics.Bitmap.createScaledBitmap(
                    bitmap, 449, 756, true)
                runCatching {
                    manager.updateAppWidget(id, buildRemoteViews(context, id).apply {
                        setViewVisibility(R.id.widget_placeholder, android.view.View.GONE)
                        setViewVisibility(R.id.slice_0, android.view.View.VISIBLE)
                        setImageViewBitmap(R.id.slice_0, small)
                    })
                }
            }
        }
    }

    /**
     * Delivers [bitmap] as [slices] horizontal slices, ONE Binder
     * transaction per slice: slice 0 in the full update (which also
     * resets every other slice to GONE and hides the placeholder),
     * slices 1..n-1 via partiallyUpdateAppWidget. Putting all slices in
     * a single RemoteViews would parcel the full multi-MB total at once
     * and the launcher would refuse it again.
     */
    private fun deliverSliced(
        context: Context,
        manager: AppWidgetManager,
        widgetId: Int,
        bitmap: android.graphics.Bitmap,
        slices: Int,
    ): Result<Unit> = runCatching {
        val n = slices.coerceIn(1, sliceIds.size)
        val sliceH = bitmap.height / n
        fun slice(i: Int) = android.graphics.Bitmap.createBitmap(
            bitmap, 0, i * sliceH, bitmap.width,
            if (i == n - 1) bitmap.height - i * sliceH else sliceH,
        )
        manager.updateAppWidget(widgetId, buildRemoteViews(context, widgetId).apply {
            setViewVisibility(R.id.widget_placeholder, android.view.View.GONE)
            setViewVisibility(R.id.slice_0, android.view.View.VISIBLE)
            setImageViewBitmap(R.id.slice_0, slice(0))
        })
        for (i in 1 until n) {
            val partial = RemoteViews(context.packageName, R.layout.widget_layout).apply {
                setViewVisibility(sliceIds[i], android.view.View.VISIBLE)
                setImageViewBitmap(sliceIds[i], slice(i))
            }
            manager.partiallyUpdateAppWidget(widgetId, partial)
        }
    }

    private fun actionIntent(context: Context, action: String, widgetId: Int): PendingIntent {
        val intent = Intent(context, KgWidgetReceiver::class.java).apply {
            this.action = action
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
        }
        return PendingIntent.getBroadcast(
            context, widgetId * 10 + (action.hashCode() and 0x7), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun buildRemoteViews(context: Context, widgetId: Int): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_layout)
        views.setOnClickPendingIntent(
            R.id.zone_prev, actionIntent(context, KgWidgetReceiver.ACTION_PREV, widgetId))
        views.setOnClickPendingIntent(
            R.id.zone_next, actionIntent(context, KgWidgetReceiver.ACTION_NEXT, widgetId))
        views.setOnClickPendingIntent(
            R.id.zone_refresh, actionIntent(context, KgWidgetReceiver.ACTION_REFRESH, widgetId))
        val claude = Intent(Intent.ACTION_VIEW, Uri.parse(Prefs.claudeUrl(context)))
        views.setOnClickPendingIntent(
            R.id.zone_claude,
            PendingIntent.getActivity(
                context, widgetId * 10 + 4, claude,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            ),
        )
        val openPi = PendingIntent.getActivity(
            context, widgetId * 10 + 5, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        views.setOnClickPendingIntent(R.id.zone_body, openPi)
        views.setOnClickPendingIntent(R.id.zone_date, openPi)
        return views
    }

    /**
     * Fetches fresh HTML + dashboard for [date] (null = today), updates the
     * cache and re-renders. Serialised so rapid taps queue; a superseded
     * fetch only fills the per-day cache and leaves the newest tap to render.
     */
    suspend fun refresh(context: Context, date: LocalDate?): Boolean {
        val gen = generation.incrementAndGet()
        return fetchMutex.withLock {
            val effective = date ?: todayBucharest()
            val result = withContext(Dispatchers.IO) {
                HtmlSource.fetchFresh(context)
                Api.fetch(context, date)
            }
            val ok = when (result) {
                is FetchResult.Ok -> {
                    val stillShown =
                        Nav.effective(Prefs.selectedDate(context), todayBucharest()) == effective
                    if (stillShown) Prefs.saveCache(context, result.json, result.dashboard.azi)
                    else Prefs.saveCachePerDay(context, result.json, result.dashboard.azi)
                    true
                }
                is FetchResult.Err -> {
                    if (Prefs.cachedForDate(context) != effective) {
                        context.getSharedPreferences("kg_cache", Context.MODE_PRIVATE)
                            .edit().remove("json").remove("json_date").apply()
                    }
                    Prefs.markStale(context, result.messageRo)
                    false
                }
            }
            if (gen == generation.get()) {
                Prefs.setLoading(context, false)
                renderAll(context, loading = false)
            }
            ok
        }
    }

    /** ‹ / › tap: instant loading render with the target day, then fetch. */
    suspend fun navigate(context: Context, forward: Boolean) {
        val today = todayBucharest()
        val selected = Prefs.selectedDate(context)
        val (changed, target) =
            if (forward) Nav.next(selected, today) else Nav.prev(selected, today)
        if (!changed) return
        Prefs.setSelectedDate(context, target)
        Prefs.setLoading(context, true)
        renderAll(context, loading = true)
        refresh(context, target)
    }

    /** ↻ tap: instant loading render, then fetch the shown day. */
    suspend fun manualRefresh(context: Context) {
        Prefs.setLoading(context, true)
        renderAll(context, loading = true)
        refresh(context, Prefs.selectedDate(context))
    }

    fun schedulePeriodic(context: Context) {
        val request = PeriodicWorkRequestBuilder<RefreshWorker>(30, TimeUnit.MINUTES)
            .setConstraints(
                Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
            )
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            "kg-refresh", ExistingPeriodicWorkPolicy.KEEP, request
        )
    }
}

class RefreshWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        // Periodic refresh follows today unless the user pinned a past day.
        // It also picks up new hosted HTML, so layout updates land by themselves.
        val selected = Prefs.selectedDate(applicationContext)
        val ok = Refresher.refresh(applicationContext, selected)
        return if (ok) Result.success() else Result.retry()
    }
}
