package com.yuchun1108.cwaweather.widget

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** 放一個真的小工具，供排程測試使用。需先執行 adb shell appwidget grantbind。 */
@RunWith(AndroidJUnit4::class)
class PlaceWidgetTest {
    @Test fun place() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val id = AppWidgetHost(app, 1).allocateAppWidgetId()
        assertTrue(AppWidgetManager.getInstance(app).bindAppWidgetIdIfAllowed(id, ComponentName(app, WeatherWidgetReceiver::class.java)))
        Thread.sleep(5000)
    }
}
