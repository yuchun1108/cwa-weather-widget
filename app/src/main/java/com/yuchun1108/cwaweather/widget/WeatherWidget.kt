package com.yuchun1108.cwaweather.widget

import android.content.Context
import android.util.TypedValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.CircularProgressIndicator
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.yuchun1108.cwaweather.R
import com.yuchun1108.cwaweather.core.DayView
import com.yuchun1108.cwaweather.core.TAIPEI
import com.yuchun1108.cwaweather.core.WeatherDeriver
import com.yuchun1108.cwaweather.core.WeatherKind
import com.yuchun1108.cwaweather.core.WeatherView
import com.yuchun1108.cwaweather.data.AppState
import com.yuchun1108.cwaweather.data.RefreshWorker
import com.yuchun1108.cwaweather.data.Status
import com.yuchun1108.cwaweather.data.Store
import com.yuchun1108.cwaweather.ui.MainActivity
import java.time.Instant
import java.time.format.DateTimeFormatter

class WeatherWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = WeatherWidget()

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        RefreshWorker.schedule(context)
        RefreshWorker.refreshNow(context)
    }
}

class RefreshAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        Store.init(context)
        Store.setRefreshing(true)
        WeatherWidget().update(context, glanceId)
        RefreshWorker.refreshNow(context)
    }
}

class WeatherWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        Store.init(context)
        provideContent {
            val state by Store.state.collectAsState()
            GlanceTheme { WidgetContent(state, System.currentTimeMillis()) }
        }
    }
}

/** 依實際寬高決定排版；[w] x [h] 是設計稿的大小（dp），用來計算縮放比例。 */
private enum class Layout(val w: Int, val h: Int, val padX: Int, val padY: Int) {
    S2X1(179, 96, 14, 8), S3X1(276, 96, 12, 6), S4X1(374, 96, 16, 6),
    S2X2(179, 204, 14, 12), S3X2(276, 204, 14, 12), S4X2(374, 204, 16, 12);

    companion object {
        fun of(width: Dp, height: Dp): Layout {
            val tall = height >= 150.dp
            return when {
                width < 228.dp -> if (tall) S2X2 else S2X1
                width < 325.dp -> if (tall) S3X2 else S3X1
                else -> if (tall) S4X2 else S4X1
            }
        }
    }
}

/** 以設計稿數值換算成這次版面的大小。文字不隨系統字級放大，否則固定高度的格子會被裁切。 */
private class Scale(private val context: Context, private val factor: Float) {
    fun dp(value: Int): Dp = (value * factor).dp

    fun text(value: Int): TextUnit {
        val metrics = context.resources.displayMetrics
        val px = value * factor * metrics.density
        return if (android.os.Build.VERSION.SDK_INT >= 34) {
            TypedValue.convertPixelsToDimension(TypedValue.COMPLEX_UNIT_SP, px, metrics).sp
        } else {
            (px / (metrics.density * context.resources.configuration.fontScale)).sp
        }
    }
}

@Composable
internal fun WidgetContent(state: AppState, now: Long) {
    val size = LocalSize.current
    val layout = Layout.of(size.width, size.height)
    val factor = minOf(size.width.value / layout.w, size.height.value / layout.h).coerceIn(0.7f, 1.3f)
    val s = Scale(LocalContext.current, factor)
    val view = state.data?.let { WeatherDeriver.derive(it, now) }

    Box(
        modifier = GlanceModifier.fillMaxSize()
            .appWidgetBackground()
            .background(GlanceTheme.colors.widgetBackground)
            .cornerRadius(android.R.dimen.system_app_widget_background_radius)
            .clickable(actionStartActivity<MainActivity>())
            .padding(horizontal = s.dp(layout.padX), vertical = s.dp(layout.padY)),
        contentAlignment = Alignment.Center,
    ) {
        if (view == null) {
            T(state.status.hint, 14, s, strong = true, maxLines = 3, align = TextAlign.Center)
        } else {
            val note = Note.of(state, now)
            when (layout) {
                Layout.S2X1 -> Compact(view, note, s)
                Layout.S3X1 -> Row(GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                    Narrow(view, note, s)
                    VerticalLine(s, 8)
                    Days(view.days.take(3), 12, 22, s, GlanceModifier.defaultWeight())
                }
                Layout.S4X1 -> Row(GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                    Compact(view, note, s, GlanceModifier.width(s.dp(162)))
                    VerticalLine(s, 10)
                    Days(view.days.take(3), 12, 22, s, GlanceModifier.defaultWeight())
                }
                Layout.S2X2 -> Column(GlanceModifier.fillMaxSize()) {
                    Compact(view, note, s)
                    Spacer(GlanceModifier.defaultWeight())
                    Box(
                        GlanceModifier.fillMaxWidth().height(1.dp).background(GlanceTheme.colors.outline),
                    ) {}
                    Spacer(GlanceModifier.defaultWeight())
                    Days(view.days.take(3), 12, 24, s, GlanceModifier.fillMaxWidth())
                }
                Layout.S3X2 -> Large(view, note, state.refreshing, 4, 44, 42, s)
                Layout.S4X2 -> Large(view, note, state.refreshing, 5, 54, 50, s)
            }
        }
    }
}

/** 資料過舊或更新失敗時要提醒的文字。 */
private class Note(val long: String, val short: String) {
    companion object {
        private val clock = DateTimeFormatter.ofPattern("HH:mm")
        private val dated = DateTimeFormatter.ofPattern("M/d HH:mm")

        fun of(state: AppState, now: Long): Note? {
            val data = state.data ?: return null
            // 當前資訊超過 90 分鐘，或預報超過 6 小時沒更新，都要標示。
            val forecastAt = data.forecastAt ?: data.fetchedAt
            val oldForecast = now - forecastAt > 6 * 3_600_000L
            val fetched = if (oldForecast) forecastAt else data.fetchedAt
            val old = oldForecast || now - fetched > 90 * 60_000L
            if (!old && state.status in setOf(Status.OK, Status.NETWORK, Status.ERROR)) return null
            if (state.status !in setOf(Status.OK, Status.NETWORK, Status.ERROR)) {
                return Note(state.status.label, state.status.shortLabel)
            }
            val time = Instant.ofEpochMilli(fetched).atZone(TAIPEI)
            val sameDay = time.toLocalDate() == Instant.ofEpochMilli(now).atZone(TAIPEI).toLocalDate()
            return Note(
                time.format(if (sameDay) clock else dated) + " 的資料",
                time.format(if (sameDay) clock else DateTimeFormatter.ofPattern("M/d")),
            )
        }
    }
}

/** 2x1 全部、2x2 上半、4x1 左半共用。 */
@Composable
private fun Compact(
    view: WeatherView,
    note: Note?,
    s: Scale,
    modifier: GlanceModifier = GlanceModifier.fillMaxWidth(),
) {
    Column(modifier) {
        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            WeatherIcon(view.kind, view.night, 36, s)
            Spacer(GlanceModifier.width(s.dp(5)))
            T(degree(view.temp), 34, s, strong = true)
            Spacer(GlanceModifier.defaultWeight())
            Column(horizontalAlignment = Alignment.End) {
                T(note?.short ?: shortWeather(view), 12, s, strong = true)
                T("體感 ${degree(view.apparent)}", 12, s, soft = true)
            }
        }
        Spacer(GlanceModifier.height(s.dp(3)))
        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            HighLow(view, 13, s)
            Spacer(GlanceModifier.defaultWeight())
            Rain(view.pop, 13, s)
        }
    }
}

/** 3x1 左側。 */
@Composable
private fun Narrow(view: WeatherView, note: Note?, s: Scale) {
    Column(GlanceModifier.width(s.dp(90))) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            WeatherIcon(view.kind, view.night, 28, s)
            Spacer(GlanceModifier.width(s.dp(5)))
            T(degree(view.temp), 27, s, strong = true)
        }
        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            T(note?.short ?: "體感 ${degree(view.apparent)}", 12, s, soft = true)
            Spacer(GlanceModifier.defaultWeight())
            Rain(view.pop, 12, s)
        }
        HighLow(view, 12, s)
    }
}

/** 3x2 與 4x2。 */
@Composable
private fun Large(view: WeatherView, note: Note?, refreshing: Boolean, days: Int, icon: Int, temp: Int, s: Scale) {
    Column(GlanceModifier.fillMaxSize()) {
        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            WeatherIcon(view.kind, view.night, icon, s)
            Spacer(GlanceModifier.width(s.dp(6)))
            T(degree(view.temp), temp, s, strong = true)
            Spacer(GlanceModifier.width(s.dp(10)))
            Column(GlanceModifier.defaultWeight()) {
                Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    T(
                        "${view.place.town} · ${if (days >= 5) view.weather else shortWeather(view)}",
                        13, s, strong = true, modifier = GlanceModifier.defaultWeight(),
                    )
                    Refresh(refreshing, s)
                }
                T(
                    "體感 ${degree(view.apparent)}" + (note?.let { " · ${it.long}" } ?: ""),
                    13, s, soft = true,
                )
                Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    HighLow(view, 13, s)
                    if (days >= 5) {
                        Spacer(GlanceModifier.width(s.dp(14)))
                        T("降雨 ", 13, s, soft = true)
                    } else {
                        Spacer(GlanceModifier.defaultWeight())
                    }
                    Rain(view.pop, 13, s)
                }
            }
        }
        Spacer(GlanceModifier.height(s.dp(8)))
        Box(
            GlanceModifier.fillMaxWidth().defaultWeight()
                .background(GlanceTheme.colors.secondaryContainer)
                .cornerRadius(16.dp)
                .padding(horizontal = s.dp(4)),
            contentAlignment = Alignment.Center,
        ) {
            Days(view.days.take(days), 13, 24, s, GlanceModifier.fillMaxWidth(), onContainer = true)
        }
    }
}

@Composable
private fun Days(
    days: List<DayView>,
    text: Int,
    icon: Int,
    s: Scale,
    modifier: GlanceModifier,
    onContainer: Boolean = false,
) {
    val ink = if (onContainer) GlanceTheme.colors.onSecondaryContainer else GlanceTheme.colors.onSurface
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        days.forEach { day ->
            Column(GlanceModifier.defaultWeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                T(day.weekday, text, s, strong = true, color = ink)
                WeatherIcon(day.kind, night = false, icon, s)
                Row {
                    T(degree(day.high), text, s, strong = true, color = ink)
                    T(" " + degree(day.low), text, s, soft = true)
                }
                Rain(day.pop, text, s)
            }
        }
    }
}

@Composable
private fun HighLow(view: WeatherView, text: Int, s: Scale) {
    Row {
        T("↑${degree(view.high)}", text, s, strong = true)
        T(" ↓${degree(view.low)}", text, s, soft = true)
    }
}

@Composable
private fun Rain(pop: Int?, text: Int, s: Scale) {
    if (pop == null) {
        T("—", text, s, soft = true)
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Image(
            ImageProvider(R.drawable.ic_drop),
            contentDescription = "降雨機率",
            modifier = GlanceModifier.size(s.dp(text - 2)),
            colorFilter = ColorFilter.tint(GlanceTheme.colors.primary),
        )
        T("$pop%", text, s, strong = true, color = GlanceTheme.colors.primary)
    }
}

@Composable
private fun Refresh(refreshing: Boolean, s: Scale) {
    Box(
        GlanceModifier.width(s.dp(36)).height(s.dp(22)).clickable(actionRunCallback<RefreshAction>()),
        contentAlignment = Alignment.CenterEnd,
    ) {
        if (refreshing) {
            CircularProgressIndicator(GlanceModifier.size(s.dp(18)), color = GlanceTheme.colors.primary)
        } else {
            Image(
                ImageProvider(R.drawable.ic_refresh),
                contentDescription = "重新整理",
                modifier = GlanceModifier.size(s.dp(18)),
                colorFilter = ColorFilter.tint(GlanceTheme.colors.onSurfaceVariant),
            )
        }
    }
}

@Composable
private fun VerticalLine(s: Scale, gap: Int) {
    Spacer(GlanceModifier.width(s.dp(gap)))
    Box(GlanceModifier.width(1.dp).fillMaxHeight().padding(vertical = s.dp(8))) {
        Box(GlanceModifier.width(1.dp).fillMaxHeight().background(GlanceTheme.colors.outline)) {}
    }
    Spacer(GlanceModifier.width(s.dp(gap / 2)))
}

@Composable
private fun WeatherIcon(kind: WeatherKind, night: Boolean, size: Int, s: Scale) {
    val drawable = when (kind) {
        WeatherKind.CLEAR -> if (night) R.drawable.wx_clear_night else R.drawable.wx_clear_day
        WeatherKind.PARTLY -> if (night) R.drawable.wx_partly_night else R.drawable.wx_partly_day
        WeatherKind.CLOUDY -> R.drawable.wx_cloudy
        WeatherKind.OVERCAST -> R.drawable.wx_overcast
        WeatherKind.RAIN -> R.drawable.wx_rain
        WeatherKind.THUNDER -> R.drawable.wx_thunder
        WeatherKind.SNOW -> R.drawable.wx_snow
        WeatherKind.FOG -> R.drawable.wx_fog
    }
    Image(ImageProvider(drawable), contentDescription = kind.label, modifier = GlanceModifier.size(s.dp(size)))
}

@Composable
private fun T(
    text: String,
    size: Int,
    s: Scale,
    strong: Boolean = false,
    soft: Boolean = false,
    color: ColorProvider = if (soft) GlanceTheme.colors.onSurfaceVariant else GlanceTheme.colors.onSurface,
    maxLines: Int = 1,
    align: TextAlign = TextAlign.Start,
    modifier: GlanceModifier = GlanceModifier,
) {
    Text(
        text,
        modifier = modifier,
        maxLines = maxLines,
        style = TextStyle(
            color = color,
            fontSize = s.text(size),
            fontWeight = if (strong) FontWeight.Medium else FontWeight.Normal,
            textAlign = align,
        ),
    )
}

private fun degree(value: Int?): String = if (value == null) "—" else "$value°"

/** 窄版面放不下「多雲午後短暫雷陣雨」這類長句，改用類別名稱。 */
private fun shortWeather(view: WeatherView): String =
    if (view.weather.length <= 4) view.weather else view.kind.label
