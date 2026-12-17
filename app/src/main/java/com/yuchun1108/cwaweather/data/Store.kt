package com.yuchun1108.cwaweather.data

import android.content.Context
import android.content.SharedPreferences
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.yuchun1108.cwaweather.core.Station
import com.yuchun1108.cwaweather.core.WeatherData
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/** [label] 給較寬的版面，[shortLabel] 給 2x1 這類窄版面，[hint] 給還沒有任何資料時的整面提示。 */
enum class Status(val label: String, val shortLabel: String, val hint: String) {
    OK("", "", "正在取得天氣…"),
    NO_KEY("尚未設定授權碼", "未設定", "點一下，設定氣象署授權碼"),
    BAD_KEY("授權碼無效", "授權失效", "授權碼無效，點一下重新設定"),
    NO_PERMISSION("沒有位置權限", "無權限", "點一下，允許取得位置"),
    NO_LOCATION("無法取得位置", "無定位", "無法取得位置，請開啟定位"),
    OUTSIDE("不在服務範圍", "範圍外", "目前位置不在臺灣，沒有資料"),
    NETWORK("離線", "離線", "無法連線，網路恢復後會自動更新"),
    ERROR("更新失敗", "更新失敗", "資料讀取失敗，點一下查看原因"),
}

data class AppState(
    val data: WeatherData? = null,
    val status: Status = Status.OK,
    val detail: String? = null,
    val lastAttempt: Long = 0,
    val refreshing: Boolean = false,
)

/** 設定與最近一次的天氣資料。小工具與設定頁在同一個行程，共用 [state]。 */
object Store {
    private lateinit var prefs: SharedPreferences
    private val gson = Gson()
    private val mutable = MutableStateFlow(AppState())
    val state: StateFlow<AppState> get() = mutable

    @Synchronized
    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.applicationContext.getSharedPreferences("store", Context.MODE_PRIVATE)
        mutable.value = AppState(
            data = read("data", object : TypeToken<WeatherData>() {}),
            status = prefs.getString("status", null)
                ?.let { name -> Status.entries.firstOrNull { it.name == name } }
                ?: if (apiKey.isBlank()) Status.NO_KEY else Status.OK,
            detail = prefs.getString("detail", null),
            lastAttempt = prefs.getLong("lastAttempt", 0),
        )
    }

    var apiKey: String
        get() = prefs.getString("apiKey", "").orEmpty()
        set(value) = prefs.edit().putString("apiKey", value.trim()).apply()

    var lastLocation: Pair<Double, Double>?
        get() = prefs.getString("location", null)?.split(',')
            ?.mapNotNull { it.toDoubleOrNull() }
            ?.takeIf { it.size == 2 }
            ?.let { it[0] to it[1] }
        set(value) = prefs.edit().putString("location", value?.let { "${it.first},${it.second}" }).apply()

    /** 測站清單很少變動，每 14 天才重新下載一次。 */
    fun stations(now: Long): List<Station>? =
        if (now - prefs.getLong("stationsAt", 0) > 14 * 24 * 3_600_000L) null
        else read("stations", object : TypeToken<List<Station>>() {})

    fun saveStations(list: List<Station>, now: Long) =
        prefs.edit().putString("stations", gson.toJson(list)).putLong("stationsAt", now).apply()

    fun setRefreshing(value: Boolean) = mutable.update { it.copy(refreshing = value) }

    fun finish(status: Status, detail: String?, now: Long, data: WeatherData? = null) {
        mutable.update {
            it.copy(data = data ?: it.data, status = status, detail = detail, lastAttempt = now, refreshing = false)
        }
        prefs.edit().apply {
            if (data != null) putString("data", gson.toJson(data))
            putString("status", status.name)
            putString("detail", detail)
            putLong("lastAttempt", now)
        }.apply()
    }

    /** 只存新資料，狀態與說明維持原樣；背景更新正在安靜重試時使用。 */
    fun keep(data: WeatherData?) {
        mutable.update { it.copy(data = data ?: it.data, refreshing = false) }
        if (data != null) prefs.edit().putString("data", gson.toJson(data)).apply()
    }

    private fun <T> read(key: String, type: TypeToken<T>): T? =
        prefs.getString(key, null)?.let { runCatching { gson.fromJson(it, type) }.getOrNull() }
}
