package ro.sorin.kgtracker.widget

import android.content.Context
import androidx.glance.appwidget.updateAll
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import ro.sorin.kgtracker.data.Api
import ro.sorin.kgtracker.data.FetchResult
import ro.sorin.kgtracker.data.Prefs
import ro.sorin.kgtracker.data.todayBucharest
import java.time.LocalDate
import java.util.concurrent.TimeUnit

object Refresher {
    // Serialises fetches so rapid ‹ › taps queue instead of racing;
    // each tap already redrew instantly with its target day + loading.
    private val fetchMutex = kotlinx.coroutines.sync.Mutex()
    /** Fetch [date] (null = today), update cache, redraw widgets. */
    suspend fun refresh(context: Context, date: LocalDate?): Boolean =
        fetchMutex.withLock { refreshLocked(context, date) }

    private suspend fun refreshLocked(context: Context, date: LocalDate?): Boolean {
        val effective = date ?: todayBucharest()
        val result = withContext(Dispatchers.IO) { Api.fetch(context, date) }
        val ok = when (result) {
            is FetchResult.Ok -> {
                val stillShown = Nav.effective(Prefs.selectedDate(context), todayBucharest()) == effective
                if (stillShown) {
                    Prefs.saveCache(context, result.json, result.dashboard.azi)
                } else {
                    // User already navigated on: keep it only as per-day cache.
                    Prefs.saveCachePerDay(context, result.json, result.dashboard.azi)
                }
                true
            }
            is FetchResult.Err -> {
                // Never serve a wrong-day cache as today: if the cache is for
                // another day than requested, drop it instead of marking stale.
                if (Prefs.cachedForDate(context) != effective) {
                    context.getSharedPreferences("kg_cache", Context.MODE_PRIVATE)
                        .edit().remove("json").remove("json_date").apply()
                }
                Prefs.markStale(context, result.messageRo)
                false
            }
        }
        KgWidget().updateAll(context)
        return ok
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
        // Periodic refresh always follows today unless the user pinned a past day.
        val selected = Prefs.selectedDate(applicationContext)
        val ok = Refresher.refresh(applicationContext, selected)
        return if (ok) Result.success() else Result.retry()
    }
}
