package com.yuchun1108.cwaweather.ui

import android.Manifest
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yuchun1108.cwaweather.core.TAIPEI
import com.yuchun1108.cwaweather.core.WeatherDeriver
import com.yuchun1108.cwaweather.data.AppState
import com.yuchun1108.cwaweather.data.LocationSource
import com.yuchun1108.cwaweather.data.RefreshWorker
import com.yuchun1108.cwaweather.data.Status
import com.yuchun1108.cwaweather.data.Store
import com.yuchun1108.cwaweather.data.WeatherRepository
import com.yuchun1108.cwaweather.widget.WeatherWidgetReceiver
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.format.DateTimeFormatter

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val colors = if (isSystemInDarkTheme()) dynamicDarkColorScheme(this) else dynamicLightColorScheme(this)
            MaterialTheme(colorScheme = colors) { SettingsScreen() }
        }
    }
}

@Composable
private fun SettingsScreen() {
    val context = LocalContext.current
    val state by Store.state.collectAsStateWithLifecycle()
    var resumes by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        resumes++
        onPauseOrDispose { }
    }

    Scaffold { insets ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(insets)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("氣象小工具", style = MaterialTheme.typography.headlineMedium)
            StatusCard(state) { RefreshWorker.refreshNow(context) }
            KeyCard { RefreshWorker.refreshNow(context) }
            LocationCard(resumes) { RefreshWorker.refreshNow(context) }
            WidgetCard()
            Text(
                "資料來源：交通部中央氣象署（政府資料開放授權）。鄉鎮界線：內政部，經 taiwan-atlas 轉製。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun StatusCard(state: AppState, onRefresh: () -> Unit) {
    val format = remember { DateTimeFormatter.ofPattern("M/d HH:mm") }
    Section("目前狀態") {
        val data = state.data
        if (data != null) {
            val view = WeatherDeriver.derive(data, System.currentTimeMillis())
            Text("${view.place.county}${view.place.town}　${view.weather}　${view.temp ?: "—"}°C（體感 ${view.apparent ?: "—"}°C）")
            Text("溫度來源：${view.source.label}", style = MaterialTheme.typography.bodyMedium)
            Text(
                "當前資訊更新：${Instant.ofEpochMilli(data.fetchedAt).atZone(TAIPEI).format(format)}\n" +
                    "預報更新：${Instant.ofEpochMilli(data.forecastAt ?: data.fetchedAt).atZone(TAIPEI).format(format)}",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        if (state.status != Status.OK) {
            Text(
                state.status.label + (state.detail?.let { "：$it" } ?: ""),
                color = MaterialTheme.colorScheme.error,
            )
        } else if (data == null) {
            Text("還沒有資料")
        }
        Button(onClick = onRefresh, enabled = !state.refreshing) {
            Text(if (state.refreshing) "更新中…" else "立即更新")
        }
    }
}

@Composable
private fun KeyCard(onSaved: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var key by remember { mutableStateOf(Store.apiKey) }
    var visible by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }

    Section("氣象署授權碼") {
        OutlinedTextField(
            value = key,
            onValueChange = { key = it; result = null },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("授權碼") },
            placeholder = { Text("CWA-…") },
            singleLine = true,
            visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = { TextButton({ visible = !visible }) { Text(if (visible) "隱藏" else "顯示") } },
        )
        Text("只存在這支手機，只會傳給氣象署。", style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    Store.apiKey = key
                    key = Store.apiKey
                    result = "已儲存"
                    onSaved()
                },
                enabled = key.isNotBlank(),
            ) { Text("儲存") }
            OutlinedButton(
                onClick = {
                    testing = true
                    scope.launch {
                        result = WeatherRepository.testConnection(key)
                        testing = false
                    }
                },
                enabled = key.isNotBlank() && !testing,
            ) { Text(if (testing) "測試中…" else "測試連線") }
        }
        result?.let { Text(it) }
        TextButton({
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://opendata.cwa.gov.tw/user/authkey")))
        }) { Text("還沒有授權碼？到氣象署免費申請") }
    }
}

@Composable
private fun LocationCard(resumes: Int, onGranted: () -> Unit) {
    val context = LocalContext.current
    val source = remember { LocationSource(context.applicationContext) }
    var answers by remember { mutableIntStateOf(0) }
    val foreground = remember(resumes, answers) { source.hasForeground() }
    val background = remember(resumes, answers) { source.hasBackground() }

    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        answers++
        if (granted) onGranted()
    }

    Section("位置權限") {
        when {
            !foreground -> {
                Text("需要概略位置，才能顯示所在鄉鎮的天氣。位置只在手機內換算成鄉鎮名稱。")
                Button({ ask.launch(Manifest.permission.ACCESS_COARSE_LOCATION) }) { Text("允許位置") }
            }
            !background -> {
                Text("再選「一律允許」，小工具才能在背景跟著你的位置更新。")
                Button({ ask.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION) }) { Text("設為一律允許") }
            }
            else -> Text("已允許，小工具會自動跟著位置更新。")
        }
        if (!foreground || !background) {
            TextButton({
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
                )
            }) { Text("按鈕沒有反應？開啟系統設定") }
        }
    }
}

@Composable
private fun WidgetCard() {
    val context = LocalContext.current
    val manager = remember { AppWidgetManager.getInstance(context) }
    Section("桌面小工具") {
        Text("長按小工具可以調整大小，從 2×1 到 4×2，內容會自動重新排版。")
        if (manager.isRequestPinAppWidgetSupported) {
            Button({
                manager.requestPinAppWidget(ComponentName(context, WeatherWidgetReceiver::class.java), null, null)
            }) { Text("加到桌面") }
        }
    }
}
