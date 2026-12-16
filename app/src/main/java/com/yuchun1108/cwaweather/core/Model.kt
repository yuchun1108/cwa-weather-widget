package com.yuchun1108.cwaweather.core

/** 時間一律是 epoch 毫秒，方便直接用 Gson 存檔。 */
/** [code] 是氣象署網站的 7 碼鄉鎮代碼，例如信義區 6300200。 */
data class Place(val county: String, val town: String, val code: String? = null)

data class TempPoint(val time: Long, val value: Double)

data class PopSlot(val start: Long, val end: Long, val percent: Int)

data class WeatherSlot(val start: Long, val end: Long, val text: String)

/** 一週預報的 12 小時時段。pop 在 3 天以後沒有資料，為 null。 */
data class Period(
    val start: Long,
    val end: Long,
    val max: Int?,
    val min: Int?,
    val pop: Int?,
    val weather: String?,
)

data class Station(val id: String, val lat: Double, val lon: Double, val hasWeather: Boolean)

data class Observation(
    val stationId: String,
    val time: Long,
    val temp: Double?,
    val high: Double?,
    val low: Double?,
    val weather: String?,
    val humidity: Double? = null,
    val wind: Double? = null,
)

/** 氣象署網站「鄉鎮預報」頁顯示的目前溫度與體感溫度。 */
data class TownNow(val time: Long, val temp: Double, val apparent: Double)

/** 目前的實際與體感溫度一律成對取自同一個來源，避免高低關係顛倒。 */
enum class CurrentSource(val label: String) {
    WEBSITE("氣象署網站鄉鎮即時資料"),
    STATION("鄰近測站觀測"),
    FORECAST("鄉鎮預報"),
}

data class ShortForecast(
    val temps: List<TempPoint>,
    val apparents: List<TempPoint>,
    val pops: List<PopSlot>,
    val weathers: List<WeatherSlot>,
)

/** 一次更新取得的全部原始資料。畫面內容由 [WeatherDeriver] 依「現在」推算，離線時也能往後推進。 */
data class WeatherData(
    val place: Place,
    val forecast: ShortForecast,
    val periods: List<Period>,
    val observation: Observation?,
    val observedWeather: String?,
    /** 當前資訊的更新時間。 */
    val fetchedAt: Long,
    val townNow: TownNow? = null,
    /** 預報的更新時間。1.0.3 以前存的資料沒有這個欄位。 */
    val forecastAt: Long? = null,
) {
    /** 預報每 30 分鐘更新；換了鄉鎮要立刻更新。扣 5 分鐘是因為每 15 分鐘的排程不會剛好準時。 */
    fun forecastFresh(at: Place, now: Long): Boolean =
        place == at && forecastAt != null && now - forecastAt in 0 until FORECAST_INTERVAL - 5 * 60_000L

    companion object {
        const val FORECAST_INTERVAL = 30 * 60_000L
    }
}

enum class WeatherKind(val label: String) {
    CLEAR("晴"),
    PARTLY("多雲時晴"),
    CLOUDY("多雲"),
    OVERCAST("陰"),
    RAIN("有雨"),
    THUNDER("雷雨"),
    SNOW("下雪"),
    FOG("有霧");

    companion object {
        fun of(text: String?): WeatherKind = when {
            text == null -> CLOUDY
            '雷' in text -> THUNDER
            '雪' in text || '冰' in text -> SNOW
            '雨' in text -> RAIN
            '霧' in text -> FOG
            '晴' in text && '雲' in text -> PARTLY
            '晴' in text -> CLEAR
            '陰' in text -> OVERCAST
            '雲' in text -> CLOUDY
            '靄' in text || '霾' in text || '塵' in text -> FOG
            else -> CLOUDY
        }
    }
}

data class DayView(val weekday: String, val kind: WeatherKind, val high: Int?, val low: Int?, val pop: Int?)

data class WeatherView(
    val place: Place,
    val weather: String,
    val kind: WeatherKind,
    val night: Boolean,
    val temp: Int?,
    val apparent: Int?,
    val pop: Int?,
    val high: Int?,
    val low: Int?,
    val days: List<DayView>,
    val source: CurrentSource,
)
