package app.kept.memory.sources

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.kept.AppGraph

/**
 * Learns from the sources that wait (see [SourceSync.step]) until none waits, the model rests, or about eight minutes
 * pass. Started whenever a source is saved; the foreground drainer also learns while Kept is open, because Gemini Nano
 * (which checks every part's names before a cloud call, and learns health sources) only works then.
 */
class SourceLearnWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val sources = AppGraph.get(applicationContext).sources
        val until = System.currentTimeMillis() + RUN_MS
        var next = 0L
        while (System.currentTimeMillis() < until) {
            next = sources.step()
            if (next != 0L) break   // nothing due now, or resting
        }
        // Resting (a busy or rate-limited model) or a part due later: come back then, instead of waiting for the next save.
        if (next != 0L && next != Long.MAX_VALUE) later(applicationContext, (next - System.currentTimeMillis()).coerceIn(30_000L, 30 * 60_000L))
        return Result.success()
    }

    companion object {
        private const val NAME = "learn-sources"
        private const val RUN_MS = 8 * 60_000L

        /** Starts learning again after [delayMs], e.g. when the model rests. */
        fun later(context: Context, delayMs: Long) = WorkManager.getInstance(context).enqueueUniqueWork("$NAME-later", ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<SourceLearnWorker>().setInitialDelay(delayMs, java.util.concurrent.TimeUnit.MILLISECONDS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build())

        /** Starts learning, unless a run is already going. */
        fun kick(context: Context) = WorkManager.getInstance(context).enqueueUniqueWork(NAME, ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<SourceLearnWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build())
    }
}
