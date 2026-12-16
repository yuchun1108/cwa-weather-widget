package com.yuchun1108.cwaweather.widget

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.yuchun1108.cwaweather.data.RefreshWorker
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class ScheduleTest {
    /** 模擬從排定 30 分鐘的舊版升級。 */
    @Test fun upgradeFrom30To15Minutes() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val manager = WorkManager.getInstance(app)
        fun minutes() = manager.getWorkInfosForUniqueWork("refresh-periodic").get()
            .filter { !it.state.isFinished }.map { it.periodicityInfo!!.repeatIntervalMillis / 60_000 }
        manager.enqueueUniquePeriodicWork(
            "refresh-periodic", ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE,
            PeriodicWorkRequestBuilder<RefreshWorker>(30, TimeUnit.MINUTES).build(),
        ).result.get()
        assertEquals(listOf(30L), minutes())
        RefreshWorker.schedule(app)
        Thread.sleep(3000)
        assertEquals(listOf(15L), minutes())
    }
}
