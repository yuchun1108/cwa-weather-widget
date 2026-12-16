package com.yuchun1108.cwaweather.data

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import androidx.glance.appwidget.updateAll
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.yuchun1108.cwaweather.widget.WeatherWidget
import com.yuchun1108.cwaweather.widget.WeatherWidgetReceiver
import kotlinx.coroutines.CancellationException
import java.util.concurrent.TimeUnit

/**
 * 三種執行方式：
 * - TICK：每 10 分鐘一次。WorkManager 的定期工作最短 15 分鐘，所以每次做完再預約下一次。
 * - MANUAL：使用者要求的立即更新，預報也一起更新。
 * - 無標記：每 30 分鐘的保險，TICK 萬一中斷時把它接回來。
 */
class RefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val context = applicationContext
        val mode = inputData.getString(MODE)
        Store.init(context)

        val sinceLast = System.currentTimeMillis() - Store.state.value.lastAttempt
        val recentlyDone = mode == null && sinceLast in 0 until TICK_MINUTES * 60_000L
        if (!recentlyDone) {
            WeatherRepository.refresh(context, force = mode == MANUAL)
            // 就算更新失敗也要重畫，讓畫面隨時間推進並標示資料時間。
            try {
                WeatherWidget().updateAll(context)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 重畫失敗不能讓排程中斷，下一次會再畫。
            }
        }
        if (mode == TICK) {
            if (hasWidget(context)) enqueueTick(context, ExistingWorkPolicy.APPEND_OR_REPLACE)
        } else {
            schedule(context)
        }
        return Result.success()
    }

    companion object {
        private const val MODE = "mode"
        private const val TICK = "tick"
        private const val MANUAL = "manual"
        const val TICK_WORK = "refresh-tick"
        const val TICK_MINUTES = 10L

        /** 可重複呼叫。不設網路條件：離線時仍需重畫小工具。桌面上沒有小工具時不做 10 分鐘更新。 */
        fun schedule(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "refresh-periodic",
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<RefreshWorker>(30, TimeUnit.MINUTES).build(),
            )
            if (hasWidget(context)) enqueueTick(context, ExistingWorkPolicy.KEEP)
        }

        fun refreshNow(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                "refresh-now",
                ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<RefreshWorker>()
                    .setInputData(workDataOf(MODE to MANUAL))
                    .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                    .build(),
            )
        }

        private fun enqueueTick(context: Context, policy: ExistingWorkPolicy) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                TICK_WORK,
                policy,
                OneTimeWorkRequestBuilder<RefreshWorker>()
                    .setInputData(workDataOf(MODE to TICK))
                    .setInitialDelay(TICK_MINUTES, TimeUnit.MINUTES)
                    .build(),
            )
        }

        private fun hasWidget(context: Context): Boolean =
            AppWidgetManager.getInstance(context)
                .getAppWidgetIds(ComponentName(context, WeatherWidgetReceiver::class.java))
                .isNotEmpty()
    }
}
