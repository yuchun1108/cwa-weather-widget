package com.yuchun1108.cwaweather.core

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId

val TAIPEI: ZoneId = ZoneId.of("Asia/Taipei")

/** 解析氣象署開放資料。以欄位鍵名（如 ApparentTemperature）辨識，不依賴中文的 ElementName。 */
object CwaParser {

    fun shortForecast(json: String, town: String): ShortForecast {
        val temps = mutableListOf<TempPoint>()
        val apparents = mutableListOf<TempPoint>()
        val pops = mutableListOf<PopSlot>()
        val weathers = mutableListOf<WeatherSlot>()
        forEachValue(json, town) { start, end, v ->
            v.number("Temperature")?.let { temps += TempPoint(start, it) }
            v.number("ApparentTemperature")?.let { apparents += TempPoint(start, it) }
            v.number("ProbabilityOfPrecipitation")?.let { pops += PopSlot(start, end, it.toInt()) }
            v.text("Weather")?.let { weathers += WeatherSlot(start, end, it) }
        }
        if (temps.isEmpty()) throw CwaException(CwaError.FORMAT, "3 天預報沒有溫度資料")
        return ShortForecast(
            temps.sortedBy { it.time },
            apparents.sortedBy { it.time },
            pops.sortedBy { it.start },
            weathers.sortedBy { it.start },
        )
    }

    fun weekly(json: String, town: String): List<Period> {
        val map = sortedMapOf<Long, Period>()
        forEachValue(json, town) { start, end, v ->
            val old = map[start] ?: Period(start, end, null, null, null, null)
            map[start] = old.copy(
                max = v.number("MaxTemperature")?.toInt() ?: old.max,
                min = v.number("MinTemperature")?.toInt() ?: old.min,
                pop = v.number("ProbabilityOfPrecipitation")?.toInt() ?: old.pop,
                weather = v.text("Weather") ?: old.weather,
            )
        }
        if (map.isEmpty()) throw CwaException(CwaError.FORMAT, "一週預報沒有資料")
        return map.values.toList()
    }

    fun stations(json: String, hasWeather: Boolean): List<Station> =
        stationObjects(json).mapNotNull { s ->
            val id = s.text("StationId") ?: return@mapNotNull null
            val wgs84 = s.obj("GeoInfo")?.array("Coordinates")
                ?.mapNotNull { it as? JsonObject }
                ?.firstOrNull { it.text("CoordinateName") == "WGS84" }
                ?: return@mapNotNull null
            val lat = wgs84.number("StationLatitude") ?: return@mapNotNull null
            val lon = wgs84.number("StationLongitude") ?: return@mapNotNull null
            Station(id, lat, lon, hasWeather)
        }

    fun observations(json: String): List<Observation> =
        stationObjects(json).mapNotNull { s ->
            val id = s.text("StationId") ?: return@mapNotNull null
            val time = s.obj("ObsTime")?.text("DateTime")?.let(::time) ?: return@mapNotNull null
            val e = s.obj("WeatherElement") ?: return@mapNotNull null
            val extreme = e.obj("DailyExtreme")
            Observation(
                stationId = id,
                time = time,
                temp = e.number("AirTemperature"),
                high = extreme?.obj("DailyHigh")?.obj("TemperatureInfo")?.number("AirTemperature"),
                low = extreme?.obj("DailyLow")?.obj("TemperatureInfo")?.number("AirTemperature"),
                weather = e.text("Weather"),
            )
        }

    fun time(text: String): Long =
        runCatching { OffsetDateTime.parse(text).toInstant().toEpochMilli() }
            .getOrElse {
                LocalDateTime.parse(text.replace(' ', 'T')).atZone(TAIPEI).toInstant().toEpochMilli()
            }

    private fun stationObjects(json: String): List<JsonObject> =
        root(json).obj("records")?.array("Station")?.mapNotNull { it as? JsonObject }
            ?: throw CwaException(CwaError.FORMAT, "觀測資料缺少 records.Station")

    private fun forEachValue(json: String, town: String, block: (Long, Long, JsonObject) -> Unit) {
        val locations = root(json).obj("records")?.array("Locations")
            ?: throw CwaException(CwaError.FORMAT, "預報資料缺少 records.Locations")
        val location = locations.mapNotNull { it as? JsonObject }
            .flatMap { it.array("Location") ?: JsonArray() }
            .mapNotNull { it as? JsonObject }
            .firstOrNull { it.text("LocationName") == town }
            ?: throw CwaException(CwaError.FORMAT, "預報資料中找不到 $town")
        location.array("WeatherElement")?.forEach { element ->
            (element as? JsonObject)?.array("Time")?.forEach timeLoop@{ t ->
                val slot = t as? JsonObject ?: return@timeLoop
                val start = (slot.text("StartTime") ?: slot.text("DataTime"))?.let(::time) ?: return@timeLoop
                val end = slot.text("EndTime")?.let(::time) ?: (start + 3 * HOUR)
                slot.array("ElementValue")?.forEach { v -> (v as? JsonObject)?.let { block(start, end, it) } }
            }
        }
    }

    private fun root(json: String): JsonObject =
        runCatching { JsonParser.parseString(json).asJsonObject }
            .getOrElse { throw CwaException(CwaError.FORMAT, "回應不是 JSON") }

    private fun JsonObject.obj(key: String): JsonObject? = get(key) as? JsonObject
    private fun JsonObject.array(key: String): JsonArray? = get(key) as? JsonArray

    /** 氣象署以 "-"、空字串、-99 表示沒有資料。 */
    private fun JsonObject.text(key: String): String? {
        val e: JsonElement = get(key) ?: return null
        if (!e.isJsonPrimitive) return null
        return e.asString.trim().takeUnless { it.isEmpty() || it == "-" || it == "X" || it.startsWith("-99") }
    }

    private fun JsonObject.number(key: String): Double? = text(key)?.toDoubleOrNull()
}

const val HOUR = 3_600_000L
