package com.yuchun1108.cwaweather.widget

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yuchun1108.cwaweather.core.CwaClient
import com.yuchun1108.cwaweather.core.CwaException
import com.yuchun1108.cwaweather.core.CwaWebsite
import com.yuchun1108.cwaweather.core.TAIPEI
import com.yuchun1108.cwaweather.core.TownLocator
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.Instant

@RunWith(AndroidJUnit4::class)
class LiveWebsiteTest {
    @Test fun readWebsite() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val towns = TownLocator(app.assets.open("towns.txt").reader()).places
        val out = StringBuilder()
        val now = System.currentTimeMillis()
        // 每個縣市取第一個鄉鎮，加上信義區
        (towns.filter { it.code == "6300200" } + towns.distinctBy { it.county }).forEach {
            val t = CwaWebsite.townNow(it.code!!, now)
            out.append("${it.county}${it.town} ${t?.let { v -> "${v.temp} / ${v.apparent} @ ${Instant.ofEpochMilli(v.time).atZone(TAIPEI)}" } ?: "FAILED"}\n")
        }
        // 不帶有效授權碼，只確認 API 主機連得到、錯誤訊息正確
        out.append("API without key: " + try { CwaClient("invalid").get("F-D0047-061"); "unexpected success" } catch (e: CwaException) { "${e.error} ${e.message}" } + "\n")
        File(app.filesDir, "shots").apply { mkdirs() }.resolve("live.txt").writeText(out.toString())
    }
}
