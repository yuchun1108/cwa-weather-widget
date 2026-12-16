package com.yuchun1108.cwaweather

import com.google.gson.Gson
import com.yuchun1108.cwaweather.core.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** 資料格式依氣象署產品說明文件；數值為虛構。 */
class CoreTest {
    private val now = CwaParser.time("2026-12-16T10:28:00+08:00")

    private fun value(key: String, v: String) = """"ElementValue":[{"$key":"$v"}]"""
    private fun at(t: String, key: String, v: String) = """{"DataTime":"2026-12-$t:00:00+08:00",${value(key, v)}}"""
    private fun span(a: String, b: String, key: String, v: String) =
        """{"StartTime":"2026-12-$a:00:00+08:00","EndTime":"2026-12-$b:00:00+08:00",${value(key, v)}}"""

    private fun location(vararg elements: String) =
        """{"success":"true","records":{"Locations":[{"LocationsName":"臺北市","Location":[
           {"LocationName":"中正區","WeatherElement":[]},
           {"LocationName":"大安區","Geocode":"63000030","WeatherElement":[${elements.joinToString(",") { """{"ElementName":"x","Time":[$it]}""" }}]}]}]}}"""

    private val short = location(
        listOf(at("16T10", "Temperature", "19"), at("16T14", "Temperature", "22"), at("16T23", "Temperature", "17"), at("17T05", "Temperature", "12")).joinToString(","),
        listOf(at("16T10", "ApparentTemperature", "17"), at("16T11", "ApparentTemperature", "18")).joinToString(","),
        listOf(span("16T09", "16T12", "ProbabilityOfPrecipitation", "20"), span("16T12", "16T15", "ProbabilityOfPrecipitation", "70")).joinToString(","),
        listOf(span("16T09", "16T12", "Weather", "多雲"), span("16T12", "16T15", "Weather", "短暫雨")).joinToString(","),
    )

    private val edges = listOf("16T06", "16T18", "17T06", "17T18", "18T06", "18T18", "19T06", "19T18", "20T06", "20T18", "21T06", "21T18", "22T06")
    private fun week(key: String, vararg v: String) =
        v.mapIndexed { i, s -> span(edges[i], edges[i + 1], key, s) }.joinToString(",")

    private val weekly = location(
        week("MaxTemperature", "22", "18", "23", "18", "24", "18", "20", "17", "19", "16", "20", "16"),
        week("MinTemperature", "17", "16", "18", "15", "18", "14", "17", "13", "16", "12", "16", "12"),
        week("ProbabilityOfPrecipitation", "20", "10", "10", "20", "0", "0", "-", "-", "-", "-", "-", "-"),
        week("Weather", "多雲", "陰", "多雲時晴", "陰", "晴", "晴", "陰短暫雨", "陰", "多雲", "陰", "多雲", "陰"),
    )

    private fun station(id: String, temp: String, weather: String, lat: String, lon: String, hi: String, lo: String) =
        """{"StationName":"s","StationId":"$id","ObsTime":{"DateTime":"2026-12-16T10:00:00+08:00"},
          "GeoInfo":{"Coordinates":[{"CoordinateName":"TWD67","StationLatitude":"1","StationLongitude":"1"},
          {"CoordinateName":"WGS84","StationLatitude":"$lat","StationLongitude":"$lon"}]},
          "WeatherElement":{"Weather":"$weather","AirTemperature":"$temp","RelativeHumidity":"77","WindSpeed":"2.0","DailyExtreme":{
          "DailyHigh":{"TemperatureInfo":{"AirTemperature":"$hi"}},"DailyLow":{"TemperatureInfo":{"AirTemperature":"$lo"}}}}}"""

    private val stationsJson = """{"records":{"Station":[
        ${station("A", "-99", "-99", "25.03", "121.54", "-99", "-99")},
        ${station("HILL", "9.5", "陰", "25.04", "121.55", "10", "8")},
        ${station("CITY", "19.4", "多雲", "25.00", "121.50", "19.8", "15.6")}]}}"""

    private fun data(): WeatherData {
        val f = CwaParser.shortForecast(short, "大安區")
        val stations = CwaParser.stations(stationsJson, true).associateBy { it.id }
        val obs = WeatherDeriver.chooseObservation(
            CwaParser.observations(stationsJson), stations, 25.03, 121.54, WeatherDeriver.nearest(f.temps, now),
        )
        return WeatherData(Place("臺北市", "大安區"), f, CwaParser.weekly(weekly, "大安區"), obs, obs?.weather, now)
    }

    @Test fun picksStationNearForecastTemperature() = assertEquals("CITY", data().observation?.stationId)

    @Test fun derivesCurrentConditions() {
        val v = WeatherDeriver.derive(data(), now)
        assertEquals(19, v.temp)
        assertEquals("測站體感：1.04*19.4 + 0.2*e - 0.65*2 - 2.7", 20, v.apparent)
        assertEquals(CurrentSource.STATION, v.source)
        assertEquals(20, v.pop)
        assertEquals("多雲", v.weather)
        assertEquals(22, v.high)
        assertEquals("觀測低溫 15.6 優先於預報", 16, v.low)
        assertFalse(v.night)
    }

    @Test fun derivesDailyForecast() {
        val d = WeatherDeriver.derive(data(), now).days
        assertEquals(listOf("週四", "週五", "週六", "週日", "週一"), d.map { it.weekday })
        assertEquals(listOf(23, 24, 20, 19, 20), d.map { it.high })
        assertEquals("低溫含前一晚到清晨", listOf(16, 15, 14, 13, 12), d.map { it.low })
        assertEquals("3 天後沒有降雨機率", listOf(20, 0, null, null, null), d.map { it.pop })
        assertEquals(WeatherKind.RAIN, d[2].kind)
        assertEquals(WeatherKind.PARTLY, d[0].kind)
    }

    @Test fun staleDataMovesForward() {
        val later = CwaParser.time("2026-12-17T11:00:00+08:00")
        val v = WeatherDeriver.derive(data(), later)
        assertEquals("週五", v.days.first().weekday)
        assertNull("過期的觀測不能當成現在溫度", v.temp)
        assertEquals("多雲時晴", v.weather)
    }

    @Test fun eveningKeepsDaytimeHigh() {
        val evening = CwaParser.time("2026-12-16T22:00:00+08:00")
        val d = data()
        val v = WeatherDeriver.derive(d.copy(observation = d.observation!!.copy(time = evening, temp = 17.2, high = 22.4)), evening)
        assertEquals(22, v.high)
        assertTrue(v.night)
    }

    @Test fun survivesGsonRoundTrip() {
        val d = data()
        assertEquals(d, Gson().fromJson(Gson().toJson(d), WeatherData::class.java))
    }

    @Test fun classifiesWeatherText() {
        mapOf(
            "晴" to WeatherKind.CLEAR, "晴時多雲" to WeatherKind.PARTLY, "陰" to WeatherKind.OVERCAST,
            "多雲午後短暫雷陣雨" to WeatherKind.THUNDER, "陰有雨" to WeatherKind.RAIN, "晴有靄" to WeatherKind.CLEAR,
        ).forEach { (t, k) -> assertEquals(t, k, WeatherKind.of(t)) }
    }

    @Test fun rejectsUnexpectedFormat() {
        val e = assertThrows(CwaException::class.java) { CwaParser.weekly("<html>", "大安區") }
        assertEquals(CwaError.FORMAT, e.error)
    }

    private val locator by lazy {
        val f = listOf("src/main/assets/towns.txt", "app/src/main/assets/towns.txt").map(::File).first { it.exists() }
        TownLocator(f.reader())
    }

    @Test fun locatesTowns() {
        assertEquals("臺北市大安區", locator.find(25.0264, 121.5435)?.let { it.county + it.town })
        assertEquals("臺北市信義區", locator.find(25.0339, 121.5645)?.let { it.county + it.town })
        assertEquals("高雄市左營區", locator.find(22.6870, 120.3075)?.let { it.county + it.town })
        assertEquals("花蓮縣花蓮市", locator.find(23.9930, 121.6010)?.let { it.county + it.town })
        assertEquals("澎湖縣馬公市", locator.find(23.5655, 119.5655)?.let { it.county + it.town })
        assertEquals("苗栗縣", locator.find(24.6870, 120.9030)?.county)
    }

    @Test fun outsideTaiwanIsNull() {
        assertNull(locator.find(35.68, 139.76))
        assertNull(locator.find(24.0, 119.0))
    }

    @Test fun everyTownHasDataset() {
        assertEquals(368, locator.places.size)
        assertEquals(ForecastDatasets.counties, locator.places.map { it.county }.toSet())
        assertEquals("F-D0047-061", ForecastDatasets.threeDays("臺北市"))
        assertEquals("F-D0047-075", ForecastDatasets.weekly("臺中市"))
    }

    // 2026-12-16 從氣象署網站取得的實際內容（節錄）
    private val website = """var GT_Time = {'C':'12/16<br>(三)<br>11:00','E':'12/16<br>(Wed.)<br>11:00'};
var GT = {
	'6300100':{'C_T':'22','C_AT':'23','F_T':'72','F_AT':'73','RH':'78','Rain':'0.0','Sunrise':'06:32','Sunset':'17:07'},
	'6300200':{'C_T':'22','C_AT':'23','F_T':'72','F_AT':'73','RH':'77','Rain':'0.0','Sunrise':'06:31','Sunset':'17:06'},
	'6300300':{'C_T':'-1','C_AT':'-4','F_T':'73','F_AT':'73','RH':'74','Rain':'0.0','Sunrise':'06:32','Sunset':'17:07'}
};"""

    @Test fun websiteValuesMatchCwaPage() {
        val at = CwaParser.time("2026-12-16T11:31:00+08:00")
        val town = CwaParser.townNow(website, "6300200", at)!!
        assertEquals(TownNow(CwaParser.time("2026-12-16T11:00:00+08:00"), 22.0, 23.0), town)
        val v = WeatherDeriver.derive(data().copy(townNow = town), at)
        assertEquals(22 to 23, v.temp to v.apparent)
        assertEquals(CurrentSource.WEBSITE, v.source)
        assertEquals(-4.0, CwaParser.townNow(website, "6300300", at)!!.apparent, 0.0)
    }

    @Test fun websiteFailureFallsBack() {
        assertNull(CwaParser.townNow("<html>改版</html>", "6300200", now))
        assertNull(CwaParser.townNow(website, "9999999", now))
        assertNull(CwaParser.townNow(website.replace("'C_T':'22'", "'C_T':'-'"), "6300200", now))
        val old = TownNow(now - 3 * HOUR, 30.0, 33.0)
        assertEquals("過期就不用", CurrentSource.STATION, WeatherDeriver.derive(data().copy(townNow = old), now).source)
    }

    @Test fun websiteTimeAcrossNewYear() {
        val js = website.replace("12/16<br>(三)<br>11:00", "12/31<br>(四)<br>23:30")
        val at = CwaParser.time("2027-01-01T00:10:00+08:00")
        assertEquals(CwaParser.time("2026-12-31T23:30:00+08:00"), CwaParser.townNow(js, "6300200", at)!!.time)
    }

    @Test fun incompleteStationUsesForecastForBoth() {
        val d = data()
        val v = WeatherDeriver.derive(d.copy(observation = d.observation!!.copy(humidity = null)), now)
        assertEquals(CurrentSource.FORECAST, v.source)
        assertEquals(19 to 17, v.temp to v.apparent)
    }

    @Test fun apparentTemperatureFormula() =
        assertEquals(23.59, WeatherDeriver.apparentTemperature(22.5, 77.0, 2.0), 0.02)

    @Test fun readsDataSavedByOlderVersion() {
        val json = com.google.gson.JsonParser.parseString(Gson().toJson(data())).asJsonObject
        json.remove("townNow")
        json.getAsJsonObject("observation").apply { remove("humidity"); remove("wind") }
        val v = WeatherDeriver.derive(Gson().fromJson(json, WeatherData::class.java), now)
        assertEquals(CurrentSource.FORECAST, v.source)
    }

    @Test fun townCodes() {
        assertEquals("6300200", locator.find(25.0339, 121.5645)?.code)
        assertEquals(368, locator.places.map { it.code }.toSet().size)
    }

    @Test fun forecastRefreshesEverySecondRun() {
        val d = data().copy(forecastAt = now)
        val here = d.place
        fun fresh(minutes: Long) = d.forecastFresh(here, now + minutes * 60_000)
        assertTrue(fresh(15))
        assertTrue(fresh(20))
        assertFalse("排程略早也算到期", fresh(26))
        assertFalse(fresh(30))
        assertFalse("換鄉鎮立即更新", d.forecastFresh(Place("臺北市", "信義區"), now + 60_000))
        assertFalse("舊版資料沒有預報時間", data().forecastFresh(here, now))
        assertFalse("手機時間往回調", fresh(-5))
    }
}
