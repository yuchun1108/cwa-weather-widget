package com.yuchun1108.cwaweather.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** 使用系統內建的定位服務，不依賴 Google Play 服務。 */
class LocationSource(private val context: Context) {
    private val manager = context.getSystemService(LocationManager::class.java)

    fun hasForeground() = granted(Manifest.permission.ACCESS_COARSE_LOCATION)
    fun hasBackground() = granted(Manifest.permission.ACCESS_BACKGROUND_LOCATION)

    @SuppressLint("MissingPermission")
    /** 系統會限制背景定位的頻率，所以 [maxAgeMillis] 內的位置直接沿用，也比較省電。 */
    suspend fun current(maxAgeMillis: Long): Location? {
        if (!hasForeground()) return null
        if (maxAgeMillis > 0) {
            lastKnown()?.takeIf { System.currentTimeMillis() - it.time in 0..maxAgeMillis }?.let { return it }
        }
        val providers = listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .filter { manager.hasProvider(it) && manager.isProviderEnabled(it) }
        for (provider in providers) {
            request(provider)?.let { return it }
        }
        return lastKnown()
    }

    @SuppressLint("MissingPermission")
    private fun lastKnown(): Location? = runCatching {
        manager.allProviders.mapNotNull { manager.getLastKnownLocation(it) }.maxByOrNull { it.time }
    }.getOrNull()

    @SuppressLint("MissingPermission")
    private suspend fun request(provider: String): Location? = withTimeoutOrNull(15_000) {
        suspendCancellableCoroutine { continuation ->
            val signal = CancellationSignal()
            continuation.invokeOnCancellation { signal.cancel() }
            try {
                manager.getCurrentLocation(provider, signal, context.mainExecutor) {
                    if (continuation.isActive) continuation.resume(it)
                }
            } catch (e: SecurityException) {
                if (continuation.isActive) continuation.resume(null)
            }
        }
    }

    private fun granted(permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
}
