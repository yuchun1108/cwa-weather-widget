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

    /**
     * 當前資訊每次都更新，預報超過 30 分鐘才更新；[force] 為 true 時全部更新。
     * 失敗時保留舊資料，只更新狀態。[quietNetworkError] 為 true 時，連線失敗也不改狀態，
     * 留給呼叫端稍後重試，避免短暫斷線就讓小工具顯示「離線」。回傳這次的結果。
     */
    suspend fun refresh(context: Context, force: Boolean, quietNetworkError: Boolean = false): Status =
        mutex.withLock {
            Store.setRefreshing(true)
            val now = System.currentTimeMillis()
            val (status, detail, data) = try {
                withContext(Dispatchers.IO) { update(context, force, now) }
            } catch (e: CancellationException) {
                Store.setRefreshing(false)
                throw e
            } catch (e: CwaException) {
                Outcome(e.status(), e.message)
            } catch (e: Exception) {
                Outcome(Status.ERROR, "未預期的錯誤（${e.javaClass.simpleName}）")
            }
            if (status == Status.NETWORK && quietNetworkError) {
                Store.keep(data)
            } else {
                Store.finish(status, detail, now, data)
            }
            status
        }

    private data class Outcome(val status: Status, val detail: String? = null, val data: WeatherData? = null)

    private fun CwaException.status() = when (error) {
        CwaError.BAD_KEY -> Status.BAD_KEY
        CwaError.NETWORK -> Status.NETWORK
        CwaError.SERVER, CwaError.FORMAT -> Status.ERROR
    }

    private suspend fun update(context: Context, force: Boolean, now: Long): Outcome {
        if (Store.apiKey.isBlank()) return Outcome(Status.NO_KEY)

        val source = LocationSource(context)
        if (!source.hasForeground()) return Outcome(Status.NO_PERMISSION)
        val (lat, lon) = source.current(maxAgeMillis = if (force) 0 else 10 * 60_000L)
            ?.let { it.latitude to it.longitude }
            ?.also { Store.lastLocation = it }
            ?: Store.lastLocation
            ?: return Outcome(Status.NO_LOCATION)

        val towns = locator ?: TownLocator(context.assets.open("towns.txt").reader()).also { locator = it }
        val place = towns.find(lat, lon) ?: return Outcome(Status.OUTSIDE)

        val old = Store.state.value.data?.takeIf { it.place == place }
        val client = CwaClient(Store.apiKey)
        var problem: CwaException? = null

        // 預報更新失敗時沿用同一鄉鎮的舊預報，不影響當前資訊。
        val base = if (!force && old != null && old.forecastFresh(place, now)) old else try {
            fetchForecast(client, place, old, now)
        } catch (e: CwaException) {
            if (old == null || e.error == CwaError.BAD_KEY) throw e
            problem = e
            old
        }

        val townNow = place.code?.let { CwaWebsite.townNow(it, now) }
        val observed = try {
            observe(client, lat, lon, WeatherDeriver.nearest(base.forecast.temps, now), now)
        } catch (e: CwaException) {
            if (e.error == CwaError.BAD_KEY) throw e
            problem = e
            null
        }
        if (townNow == null && observed == null && base === old) {
            throw problem ?: CwaException(CwaError.NETWORK, "無法取得當前資訊")
        }

        val data = base.copy(
            townNow = townNow ?: base.townNow,
            observation = if (observed != null) observed.first else base.observation,
            observedWeather = if (observed != null) observed.second else base.observedWeather,
            fetchedAt = now,
        )
        return Outcome(problem?.status() ?: Status.OK, problem?.message, data)
    }

    private fun fetchForecast(client: CwaClient, place: Place, old: WeatherData?, now: Long): WeatherData {
        val filter = mapOf("LocationName" to place.town)
        val short = CwaParser.shortForecast(
            client.get(ForecastDatasets.threeDays(place.county), filter), place.town,
        )
        val weekly = CwaParser.weekly(client.get(ForecastDatasets.weekly(place.county), filter), place.town)
        return WeatherData(
            place, short, weekly, old?.observation, old?.observedWeather, now, old?.townNow, forecastAt = now,
        )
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
