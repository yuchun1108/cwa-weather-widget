package com.yuchun1108.cwaweather.core

import java.time.Instant
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt

/** 從原始資料推算某一刻要顯示的內容。 */
object WeatherDeriver {

    private const val WEEKDAYS = "一二三四五六日"
    private const val OBSERVATION_MAX_AGE = 100 * 60_000L

    private class Current(val temp: Double?, val apparent: Double?, val source: CurrentSource)

    /** 依序採用：氣象署網站、測站、預報。 */
    private fun current(data: WeatherData, now: Long): Current {
        data.townNow?.takeIf { now - it.time <= OBSERVATION_MAX_AGE }
            ?.let { return Current(it.temp, it.apparent, CurrentSource.WEBSITE) }
        data.observation?.takeIf { now - it.time <= OBSERVATION_MAX_AGE }?.let { o ->
            apparent(o)?.let { return Current(o.temp, it, CurrentSource.STATION) }
        }
        return Current(
            nearest(data.forecast.temps, now), nearest(data.forecast.apparents, now), CurrentSource.FORECAST,
        )
    }

    private fun apparent(o: Observation): Double? =
        if (o.temp == null || o.humidity == null || o.wind == null) null
        else apparentTemperature(o.temp, o.humidity, o.wind)

    /** 氣象署採用的 Steadman (1984) 公式。溫度 °C、相對溼度 %、風速 m/s。 */
    fun apparentTemperature(temp: Double, humidity: Double, wind: Double): Double {
        val vapor = humidity / 100 * 6.105 * exp(17.27 * temp / (237.7 + temp))
        return 1.04 * temp + 0.2 * vapor - 0.65 * wind - 2.7
    }

    fun derive(data: WeatherData, now: Long): WeatherView {
        val today = date(now)
        val obs = data.observation
        val fresh = obs != null && now - obs.time <= OBSERVATION_MAX_AGE
        val current = current(data, now)
        val weather = data.observedWeather?.takeIf { fresh }
            ?: data.forecast.weathers.firstOrNull { now < it.end && it.start - now < 3 * HOUR }?.text
            ?: data.periods.firstOrNull { now < it.end }?.weather
        val kind = WeatherKind.of(weather)
        val (high, low) = todayRange(data, now, today, current.temp)
        val hour = Instant.ofEpochMilli(now).atZone(TAIPEI).hour
        return WeatherView(
            place = data.place,
            weather = weather ?: "—",
            kind = kind,
            night = hour < 6 || hour >= 18,
            temp = current.temp?.roundToInt(),
            apparent = current.apparent?.roundToInt(),
            pop = data.forecast.pops.firstOrNull { now < it.end && it.start - now < 3 * HOUR }?.percent,
            high = high,
            low = low,
            days = (1L..5L).mapNotNull { day(data.periods, today.plusDays(it)) },
            source = current.source,
        )
    }

    /** 當日已觀測到的極值，加上今天剩餘時段的預報。 */
    private fun todayRange(data: WeatherData, now: Long, today: LocalDate, temp: Double?): Pair<Int?, Int?> {
        val dayStart = startOf(today)
        val dayEnd = startOf(today.plusDays(1))
        val obs = data.observation?.takeIf { date(it.time) == today }
        val rest = data.forecast.temps.filter { it.time in now until dayEnd }.map { it.value }
        val periods = data.periods.filter { it.start >= dayStart && it.end <= dayEnd && it.end > now }
        val highs = listOfNotNull(obs?.high, temp) + rest + periods.mapNotNull { it.max?.toDouble() }
        val lows = listOfNotNull(obs?.low, temp) + rest + periods.mapNotNull { it.min?.toDouble() }
        return highs.maxOrNull()?.roundToInt() to lows.minOrNull()?.roundToInt()
    }

    /**
     * 一週預報以 12 小時為一段（06-18、18-06）。
     * 低溫多半出現在清晨，屬於「前一晚 18 點到當天 6 點」那段，所以當天的低溫要把它算進來。
     */
    private fun day(periods: List<Period>, d: LocalDate): DayView? {
        val own = periods.filter { date(it.start) == d }
        if (own.isEmpty()) return null
        val nextDay = startOf(d.plusDays(1))
        val before = periods.filter { date(it.start) == d.minusDays(1) && it.end > startOf(d) }
        val lows = (before + own.filter { it.end <= nextDay }).mapNotNull { it.min }
            .ifEmpty { own.mapNotNull { it.min } }
        val daytime = own.firstOrNull { it.end <= nextDay && it.end > startOf(d) + 12 * HOUR } ?: own.first()
        return DayView(
            weekday = "週" + WEEKDAYS[d.dayOfWeek.value - 1],
            kind = WeatherKind.of(daytime.weather),
            high = own.mapNotNull { it.max }.maxOrNull(),
            low = lows.minOrNull(),
            pop = own.mapNotNull { it.pop }.maxOrNull(),
        )
    }

    /** 距離近、且和當地預報溫度接近的測站優先，避免平地使用者選到山上的測站；能算體感溫度的測站優先。 */
    fun chooseObservation(
        candidates: List<Observation>,
        stations: Map<String, Station>,
        lat: Double,
        lon: Double,
        forecastTemp: Double?,
    ): Observation? = candidates
        .filter { it.temp != null && it.stationId in stations }
        .let { all -> all.filter { apparent(it) != null }.ifEmpty { all } }
        .minByOrNull {
            val s = stations.getValue(it.stationId)
            distanceKm(lat, lon, s.lat, s.lon) + 2 * abs(it.temp!! - (forecastTemp ?: it.temp))
        }

    fun nearest(points: List<TempPoint>, now: Long): Double? =
        points.minByOrNull { abs(it.time - now) }?.takeIf { abs(it.time - now) <= 3 * HOUR }?.value

    private fun date(t: Long): LocalDate = Instant.ofEpochMilli(t).atZone(TAIPEI).toLocalDate()
    private fun startOf(d: LocalDate): Long = d.atStartOfDay(TAIPEI).toInstant().toEpochMilli()
}
