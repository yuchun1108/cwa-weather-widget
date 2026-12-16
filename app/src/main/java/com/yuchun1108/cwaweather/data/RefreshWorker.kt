package com.yuchun1108.cwaweather.data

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
import java.util.concurrent.TimeUnit

class RefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        Store.init(applicationContext)
        WeatherRepository.refresh(applicationContext, force = inputData.getBoolean(FORCE, false))
        // 就算更新失敗也要重畫，讓畫面隨時間推進並標示資料時間。
        WeatherWidget().updateAll(applicationContext)
        return Result.success()
    }

    companion object {
        private const val FORCE = "force"

        /**
         * 每 15 分鐘更新當前資訊（WorkManager 允許的最短間隔），預報是否到期由 WeatherRepository 判斷。
         * 用 UPDATE 而不是 KEEP，才會把舊版已排定的 30 分鐘改成 15 分鐘。
         * 不設網路條件：離線時仍需重畫小工具。
         */
        fun schedule(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "refresh-periodic",
                ExistingPeriodicWorkPolicy.UPDATE,
                PeriodicWorkRequestBuilder<RefreshWorker>(15, TimeUnit.MINUTES).build(),
            )
        }

        /** 使用者要求的立即更新，預報也一起更新。 */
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
    }
}
