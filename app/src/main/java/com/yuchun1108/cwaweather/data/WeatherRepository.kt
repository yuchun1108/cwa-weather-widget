package com.yuchun1108.cwaweather.data

import android.content.Context
import com.yuchun1108.cwaweather.core.CwaClient
import com.yuchun1108.cwaweather.core.CwaError
import com.yuchun1108.cwaweather.core.CwaException
import com.yuchun1108.cwaweather.core.CwaParser
import com.yuchun1108.cwaweather.core.CwaWebsite
import com.yuchun1108.cwaweather.core.ForecastDatasets
import com.yuchun1108.cwaweather.core.Observation
import com.yuchun1108.cwaweather.core.Place
import com.yuchun1108.cwaweather.core.Station
import com.yuchun1108.cwaweather.core.TownLocator
import com.yuchun1108.cwaweather.core.WeatherData
import com.yuchun1108.cwaweather.core.WeatherDeriver
import com.yuchun1108.cwaweather.core.distanceKm
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

object WeatherRepository {
    private const val OBSERVATION_HOURLY = "O-A0001-001"
    private const val OBSERVATION_10_MIN = "O-A0003-001"
    private val mutex = Mutex()
    private var locator: TownLocator? = null

    /** 失敗時保留舊資料，只更新狀態。 */
    suspend fun refresh(context: Context) = mutex.withLock {
        Store.setRefreshing(true)
        try {
            withContext(Dispatchers.IO) { update(context) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: CwaException) {
            val status = when (e.error) {
                CwaError.BAD_KEY -> Status.BAD_KEY
                CwaError.NETWORK -> Status.NETWORK
                CwaError.SERVER, CwaError.FORMAT -> Status.ERROR
            }
            Store.finish(status, e.message, System.currentTimeMillis())
        } catch (e: Exception) {
            Store.finish(Status.ERROR, "未預期的錯誤（${e.javaClass.simpleName}）", System.currentTimeMillis())
        } finally {
            Store.setRefreshing(false)
        }
    }

    private suspend fun update(context: Context) {
        val now = System.currentTimeMillis()
        if (Store.apiKey.isBlank()) return Store.finish(Status.NO_KEY, null, now)

        val source = LocationSource(context)
        if (!source.hasForeground()) return Store.finish(Status.NO_PERMISSION, null, now)
        val (lat, lon) = source.current()?.let { it.latitude to it.longitude }
            ?.also { Store.lastLocation = it }
            ?: Store.lastLocation
            ?: return Store.finish(Status.NO_LOCATION, null, now)

        val towns = locator ?: TownLocator(context.assets.open("towns.txt").reader()).also { locator = it }
        val place = towns.find(lat, lon) ?: return Store.finish(Status.OUTSIDE, null, now)
        Store.finish(Status.OK, null, now, fetch(CwaClient(Store.apiKey), place, lat, lon, now))
    }

    private fun fetch(client: CwaClient, place: Place, lat: Double, lon: Double, now: Long): WeatherData {
        val filter = mapOf("LocationName" to place.town)
        val short = CwaParser.shortForecast(
            client.get(ForecastDatasets.threeDays(place.county), filter), place.town,
        )
        val weekly = CwaParser.weekly(client.get(ForecastDatasets.weekly(place.county), filter), place.town)

        // 觀測失敗時仍可用預報顯示，但授權碼或網路問題要往外回報。
        val (observation, weather) = try {
            observe(client, lat, lon, WeatherDeriver.nearest(short.temps, now), now)
        } catch (e: CwaException) {
            if (e.error == CwaError.BAD_KEY || e.error == CwaError.NETWORK) throw e
            null to null
        }
        val townNow = place.code?.let { CwaWebsite.townNow(it, now) }
        return WeatherData(place, short, weekly, observation, weather, now, townNow)
    }

    private fun observe(
        client: CwaClient,
        lat: Double,
        lon: Double,
        forecastTemp: Double?,
        now: Long,
    ): Pair<Observation?, String?> {
        val stations = Store.stations(now) ?: (
            CwaParser.stations(client.get(OBSERVATION_10_MIN), hasWeather = true) +
                CwaParser.stations(client.get(OBSERVATION_HOURLY), hasWeather = false)
            ).distinctBy { it.id }.also { Store.saveStations(it, now) }

        fun distance(s: Station) = distanceKm(lat, lon, s.lat, s.lon)
        val sorted = stations.filter { distance(it) <= 30 }.sortedBy(::distance)
        val manned = sorted.filter { it.hasWeather }.take(4)
        val automatic = sorted.filter { !it.hasWeather }.take(6)

        val all = buildList {
            if (manned.isNotEmpty()) addAll(query(client, OBSERVATION_10_MIN, manned))
            if (automatic.isNotEmpty()) addAll(query(client, OBSERVATION_HOURLY, automatic))
        }.filter { now - it.time <= 100 * 60_000L }

        val byId = stations.associateBy { it.id }
        val weather = all.filter { it.weather != null && it.stationId in byId }
            .minByOrNull { distance(byId.getValue(it.stationId)) }
            ?.takeIf { distance(byId.getValue(it.stationId)) <= 15 }
            ?.weather
        return WeatherDeriver.chooseObservation(all, byId, lat, lon, forecastTemp) to weather
    }

    private fun query(client: CwaClient, dataset: String, stations: List<Station>) =
        CwaParser.observations(client.get(dataset, mapOf("StationId" to stations.joinToString(",") { it.id })))

    /** 設定頁的「測試連線」：實際抓一次臺北市中正區的預報。 */
    suspend fun testConnection(apiKey: String): String = withContext(Dispatchers.IO) {
        try {
            val json = CwaClient(apiKey.trim()).get(
                ForecastDatasets.threeDays("臺北市"), mapOf("LocationName" to "中正區"),
            )
            val forecast = CwaParser.shortForecast(json, "中正區")
            "連線成功，已取得 ${forecast.temps.size} 筆溫度預報"
        } catch (e: CwaException) {
            "連線失敗：${e.message}"
        } catch (e: Exception) {
            "連線失敗：${e.javaClass.simpleName}"
        }
    }
}
