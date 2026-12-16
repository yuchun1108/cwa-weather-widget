package com.yuchun1108.cwaweather.widget

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.widget.FrameLayout
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceTheme
import androidx.glance.appwidget.ExperimentalGlanceRemoteViewsApi
import androidx.glance.appwidget.GlanceRemoteViews
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yuchun1108.cwaweather.core.*
import com.yuchun1108.cwaweather.data.AppState
import com.yuchun1108.cwaweather.data.Status
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@OptIn(ExperimentalGlanceRemoteViewsApi::class)
@RunWith(AndroidJUnit4::class)
class WidgetRenderTest {
    private val now = CwaParser.time("2026-12-16T10:28:00+08:00")
    private fun t(s: String) = CwaParser.time("2026-12-$s:00:00+08:00")

    private fun data(weather: String, temp: Double): WeatherData {
        val e = listOf("16T06", "16T18", "17T06", "17T18", "18T06", "18T18", "19T06", "19T18", "20T06", "20T18", "21T06", "21T18", "22T06").map(::t)
        val max = listOf(22, 18, 23, 18, 24, 18, 20, 17, 19, 16, 20, 16)
        val min = listOf(17, 16, 18, 16, 18, 15, 17, 14, 16, 14, 16, 12)
        val pop = listOf(20, 10, 10, 0, 0, 0, 100, 60, null, null, null, null)
        val wx = listOf("多雲", "陰", "多雲時晴", "陰", "晴", "晴", "陰短暫雨", "陰", "多雲", "陰", "陰", "陰")
        return WeatherData(
            Place("臺北市", "大安區"),
            ShortForecast(listOf(TempPoint(now, 19.0)), listOf(TempPoint(now, temp - 2)), listOf(PopSlot(t("16T09"), t("16T12"), 20)), emptyList()),
            List(12) { Period(e[it], e[it + 1], max[it], min[it], pop[it], wx[it]) },
            Observation("A", now, temp, 22.0, 16.0, weather), weather, now,
        )
    }

    @Test fun render() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(app.filesDir, "shots").apply { mkdirs() }
        val sizes = listOf(179 to 96, 276 to 96, 374 to 96, 179 to 204, 276 to 204, 374 to 204)
        val normal = AppState(data = data("多雲", 19.0), status = Status.OK)
        val long = AppState(data = data("多雲午後短暫雷陣雨", -12.0), status = Status.OUTSIDE)
        val empty = AppState(status = Status.NO_KEY)
        for ((w, h) in sizes) {
            shot(app, dir, "light_${w}x$h", normal, w, h)
            shot(app, dir, "dark_${w}x$h", normal, w, h, night = true)
            shot(app, dir, "long_${w}x$h", long, w, h)
            shot(app, dir, "font_${w}x$h", normal, w, h, font = 1.5f)
            shot(app, dir, "empty_${w}x$h", empty, w, h)
        }
        for ((w, h) in listOf(150 to 84, 235 to 84, 330 to 84, 150 to 180, 235 to 180, 330 to 180, 400 to 250)) shot(app, dir, "odd_${w}x$h", normal, w, h)
    }

    private suspend fun shot(base: Context, dir: File, name: String, state: AppState, w: Int, h: Int, night: Boolean = false, font: Float = 1f) {
        val config = Configuration(base.resources.configuration).apply {
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                if (night) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
            fontScale = font
        }
        val context = base.createConfigurationContext(config)
        val views = GlanceRemoteViews().compose(context, DpSize(w.dp, h.dp)) {
            GlanceTheme { WidgetContent(state, now) }
        }.remoteViews
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val d = context.resources.displayMetrics.density
            val pw = (w * d).toInt()
            val ph = (h * d).toInt()
            val parent = FrameLayout(context)
            parent.addView(views.apply(context, parent), FrameLayout.LayoutParams(-1, -1))
            parent.measure(View.MeasureSpec.makeMeasureSpec(pw, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(ph, View.MeasureSpec.EXACTLY))
            parent.layout(0, 0, pw, ph)
            val bitmap = Bitmap.createBitmap(pw, ph, Bitmap.Config.ARGB_8888)
            parent.draw(Canvas(bitmap))
            File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
