package com.yuchun1108.cwaweather.data

import android.content.Context
import androidx.glance.appwidget.updateAll
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.yuchun1108.cwaweather.widget.WeatherWidget
import java.util.concurrent.TimeUnit

/** 決定一次更新之後要怎麼做；抽出來方便單元測試。 */
object RetryPolicy {
    /** 背景更新連不上時，前幾次先安靜重試，不把小工具改成「離線」。 */
    const val QUIET_RETRIES = 3

    enum class Next { DONE, RETRY, RETRY_WHEN_ONLINE }

    /** 這次失敗是否先不顯示：使用者按的更新要馬上看到結果，背景更新則給幾次機會。 */
    fun quiet(manual: Boolean, attempt: Int) = !manual && attempt < QUIET_RETRIES

    fun next(status: Status, manual: Boolean, attempt: Int): Next = when {
        status != Status.NETWORK -> Next.DONE
        quiet(manual, attempt) -> Next.RETRY
        manual -> Next.RETRY_WHEN_ONLINE
        else -> Next.DONE
    }
}

class RefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        Store.init(applicationContext)
        val manual = inputData.getBoolean(FORCE, false)
        val status = WeatherRepository.refresh(
            applicationContext,
            force = manual,
            quietNetworkError = RetryPolicy.quiet(manual, runAttemptCount),
        )
        // 就算更新失敗也要重畫，讓畫面隨時間推進並標示資料時間。
        WeatherWidget().updateAll(applicationContext)
        return when (RetryPolicy.next(status, manual, runAttemptCount)) {
            RetryPolicy.Next.DONE -> Result.success()
            RetryPolicy.Next.RETRY -> Result.retry()
            RetryPolicy.Next.RETRY_WHEN_ONLINE -> {
                retryWhenOnline(applicationContext)
                Result.success()
            }
        }
    }

    companion object {
        private const val FORCE = "force"

        /**
         * 一定要宣告需要網路：Android 9 之後，沒宣告的背景工作不保證能上網，
         * 手機休眠或省電時會拿到 UnknownHostException。
         */
        private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        /**
         * 每 15 分鐘更新當前資訊（WorkManager 允許的最短間隔），預報是否到期由 WeatherRepository 判斷。
         * 沒有網路時不會執行，網路恢復後才跑；連不上時以 30 秒起跳的指數退避重試。
         * 離線期間另有 [RedrawWorker] 讓畫面隨時間推進。
         * 用 UPDATE 而不是 KEEP，已安裝的舊版排程才會換成新設定。
         */
        fun schedule(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "refresh-periodic",
                ExistingPeriodicWorkPolicy.UPDATE,
                PeriodicWorkRequestBuilder<RefreshWorker>(15, TimeUnit.MINUTES)
                    .setConstraints(online)
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                    .build(),
            )
            RedrawWorker.schedule(context)
        }

        /** 使用者要求的立即更新，預報也一起更新。不設網路條件，離線時才能馬上顯示原因。 */
        fun refreshNow(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                "refresh-now",
                ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<RefreshWorker>()
                    .setInputData(workDataOf(FORCE to true))
                    .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                    .build(),
            )
        }

        /** 立即更新連不上時，網路一恢復就再更新一次，不用等下一輪排程。 */
        private fun retryWhenOnline(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                "refresh-retry",
                ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<RefreshWorker>()
                    .setConstraints(online)
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                    .build(),
            )
        }
    }
}

/** 只重畫小工具，不連網。離線時讓「HH:mm 的資料」等提示與預報時段跟著時間更新。 */
class RedrawWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        Store.init(applicationContext)
        WeatherWidget().updateAll(applicationContext)
        return Result.success()
    }

    companion object {
        fun schedule(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "redraw-periodic",
                ExistingPeriodicWorkPolicy.UPDATE,
                PeriodicWorkRequestBuilder<RedrawWorker>(30, TimeUnit.MINUTES).build(),
            )
        }
    }
}
