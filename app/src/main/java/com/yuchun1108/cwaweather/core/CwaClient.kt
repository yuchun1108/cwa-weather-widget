package com.yuchun1108.cwaweather.core

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

enum class CwaError { BAD_KEY, NETWORK, SERVER, FORMAT }

class CwaException(val error: CwaError, message: String, cause: Throwable? = null) : Exception(message, cause)

/** 氣象署開放資料平臺 REST API。 */
class CwaClient(private val apiKey: String) {

    /** 預設把授權碼放在標頭，避免出現在網址；伺服器不接受時才改用官方文件的查詢參數。 */
    fun get(dataset: String, params: Map<String, String> = emptyMap()): String {
        val first = request(dataset, params, inHeader = true)
        val result = if (first.code == 401 || first.code == 403) request(dataset, params, inHeader = false) else first
        return when (result.code) {
            200 -> result.body
            401, 403 -> throw CwaException(CwaError.BAD_KEY, "授權碼無效（HTTP ${result.code}）")
            else -> throw CwaException(CwaError.SERVER, "氣象署伺服器回應 HTTP ${result.code}（$dataset）")
        }
    }

    private class Response(val code: Int, val body: String)

    private fun request(dataset: String, params: Map<String, String>, inHeader: Boolean): Response {
        val all = buildMap {
            put("format", "JSON")
            putAll(params)
            if (!inHeader) put("Authorization", apiKey)
        }
        val query = all.entries.joinToString("&") { (k, v) -> "$k=${URLEncoder.encode(v, "UTF-8")}" }
        // 不把底層例外訊息往外丟，因為其中可能含有帶授權碼的網址。
        try {
            val c = URL("$BASE/$dataset?$query").openConnection() as HttpURLConnection
            try {
                c.connectTimeout = 15_000
                c.readTimeout = 30_000
                c.setRequestProperty("Accept", "application/json")
                if (inHeader) c.setRequestProperty("Authorization", apiKey)
                val code = c.responseCode
                val body = if (code == 200) c.inputStream.bufferedReader().use { it.readText() } else ""
                return Response(code, body)
            } finally {
                c.disconnect()
            }
        } catch (e: IOException) {
            throw CwaException(CwaError.NETWORK, "無法連線到氣象署（${e.javaClass.simpleName}）")
        }
    }

    private companion object {
        const val BASE = "https://opendata.cwa.gov.tw/api/v1/rest/datastore"
    }
}

/**
 * 氣象署網站各縣市的鄉鎮即時資料，與網站上看到的數字相同。
 * 這不是正式的開放資料 API，隨時可能改版，所以任何失敗都只回傳 null。
 */
object CwaWebsite {
    fun townNow(code: String, now: Long): TownNow? = runCatching {
        val county = if (code.startsWith("6")) code.take(2) else code.take(5)
        val c = URL("https://www.cwa.gov.tw/Data/js/GT/TableData_GT_T_$county.js?T=${now / 60_000}")
            .openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 10_000
            c.readTimeout = 10_000
            if (c.responseCode != 200) return@runCatching null
            CwaParser.townNow(c.inputStream.bufferedReader().use { it.readText() }, code, now)
        } finally {
            c.disconnect()
        }
    }.getOrNull()
}

/** 各縣市「鄉鎮天氣預報」資料集。未來 1 週的編號是未來 3 天的編號加 2。 */
object ForecastDatasets {
    private val threeDays = mapOf(
        "宜蘭縣" to 1, "桃園市" to 5, "新竹縣" to 9, "苗栗縣" to 13, "彰化縣" to 17, "南投縣" to 21,
        "雲林縣" to 25, "嘉義縣" to 29, "屏東縣" to 33, "臺東縣" to 37, "花蓮縣" to 41, "澎湖縣" to 45,
        "基隆市" to 49, "新竹市" to 53, "嘉義市" to 57, "臺北市" to 61, "高雄市" to 65, "新北市" to 69,
        "臺中市" to 73, "臺南市" to 77, "連江縣" to 81, "金門縣" to 85,
    )

    val counties: Set<String> get() = threeDays.keys

    fun threeDays(county: String): String = id(threeDays.getValue(county))
    fun weekly(county: String): String = id(threeDays.getValue(county) + 2)

    private fun id(n: Int) = "F-D0047-%03d".format(n)
}
