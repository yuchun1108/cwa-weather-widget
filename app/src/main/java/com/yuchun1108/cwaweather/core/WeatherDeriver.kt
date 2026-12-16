package com.yuchun1108.cwaweather.core

import java.time.Instant
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt

/** 從原始資料推算某一刻要顯示的內容。 */
object WeatherDeriver {

    private const val WEEKDAYS = "一二三四五六日"
    private const val OBSERVATION_MAX_AGE = 100 * 60_000L

    fun derive(data: WeatherData, now: Long): WeatherView {
        val today = date(now)
        val obs = data.observation
        val fresh = obs != null && now - obs.time <= OBSERVATION_MAX_AGE
        val temp = obs?.temp?.takeIf { fresh } ?: nearest(data.forecast.temps, now)
        val weather = data.observedWeather?.takeIf { fresh }
            ?: data.forecast.weathers.firstOrNull { now < it.end && it.start - now < 3 * HOUR }?.text
            ?: data.periods.firstOrNull { now < it.end }?.weather
        val kind = WeatherKind.of(weather)
        val (high, low) = todayRange(data, now, today, temp)
        val hour = Instant.ofEpochMilli(now).atZone(TAIPEI).hour
        return WeatherView(
            place = data.place,
            weather = weather ?: "—",
            kind = kind,
            night = hour < 6 || hour >= 18,
            temp = temp?.roundToInt(),
            apparent = nearest(data.forecast.apparents, now)?.roundToInt(),
            pop = data.forecast.pops.firstOrNull { now < it.end && it.start - now < 3 * HOUR }?.percent,
            high = high,
            low = low,
            days = (1L..5L).mapNotNull { day(data.periods, today.plusDays(it)) },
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

    /** 距離近、且和當地預報溫度接近的測站優先，避免平地使用者選到山上的測站。 */
    fun chooseObservation(
        candidates: List<Observation>,
        stations: Map<String, Station>,
        lat: Double,
        lon: Double,
        forecastTemp: Double?,
    ): Observation? = candidates
        .filter { it.temp != null && it.stationId in stations }
        .minByOrNull {
            val s = stations.getValue(it.stationId)
            distanceKm(lat, lon, s.lat, s.lon) + 2 * abs(it.temp!! - (forecastTemp ?: it.temp))
        }

    fun nearest(points: List<TempPoint>, now: Long): Double? =
        points.minByOrNull { abs(it.time - now) }?.takeIf { abs(it.time - now) <= 3 * HOUR }?.value

    private fun date(t: Long): LocalDate = Instant.ofEpochMilli(t).atZone(TAIPEI).toLocalDate()
    private fun startOf(d: LocalDate): Long = d.atStartOfDay(TAIPEI).toInstant().toEpochMilli()
}
