package com.yuchun1108.cwaweather.widget

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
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

    /** 背景更新要宣告需要網路，系統才會在休眠或省電時給它網路；另有不連網的重畫。 */
    @Test fun refreshNeedsNetworkAndRedrawDoesNot() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val manager = WorkManager.getInstance(app)
        RefreshWorker.schedule(app)
        Thread.sleep(3000)
        fun active(name: String) = manager.getWorkInfosForUniqueWork(name).get().filter { !it.state.isFinished }
        val refresh = active("refresh-periodic").single()
        assertEquals(NetworkType.CONNECTED, refresh.constraints.requiredNetworkType)
        assertEquals(15L, refresh.periodicityInfo!!.repeatIntervalMillis / 60_000)
        val redraw = active("redraw-periodic").single()
        assertEquals(NetworkType.NOT_REQUIRED, redraw.constraints.requiredNetworkType)
        assertEquals(30L, redraw.periodicityInfo!!.repeatIntervalMillis / 60_000)
    }
}
