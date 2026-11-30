package com.example.worldmap

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Looper

/** Следит за положением телефона средствами самого Android (LocationManager). */
class LocationTracker(
    private val context: Context,
    private val onFix: (LocationFix) -> Unit
) {
    private val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private var running = false

    /** Лучшее из полученных измерений. */
    var last: LocationFix? = null
        private set

    // Все четыре метода нужны: на старых Android у них нет реализации по умолчанию.
    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) = accept(location)
        override fun onProviderEnabled(provider: String) = Unit
        override fun onProviderDisabled(provider: String) = Unit

        @Deprecated("Нужен для Android 9 и старше")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
    }

    fun hasPermission(): Boolean =
        granted(Manifest.permission.ACCESS_FINE_LOCATION) ||
            granted(Manifest.permission.ACCESS_COARSE_LOCATION)

    /** Включена ли геолокация в настройках телефона. */
    fun isEnabled(): Boolean = providers().any { manager.isProviderEnabled(it) }

    @SuppressLint("MissingPermission")
    fun start() {
        if (running || !hasPermission()) return
        for (provider in providers()) {
            manager.getLastKnownLocation(provider)?.let { accept(it) }
            manager.requestLocationUpdates(
                provider, MIN_TIME_MS, MIN_DISTANCE_M, listener, Looper.getMainLooper()
            )
            running = true
        }
    }

    fun stop() {
        if (!running) return
        manager.removeUpdates(listener)
        running = false
    }

    /** GPS доступен только при разрешении на точное местоположение. */
    private fun providers(): List<String> {
        val wanted = mutableListOf(LocationManager.NETWORK_PROVIDER)
        if (granted(Manifest.permission.ACCESS_FINE_LOCATION)) {
            wanted.add(LocationManager.GPS_PROVIDER)
        }
        return wanted.filter { it in manager.allProviders }
    }

    private fun accept(location: Location) {
        val fix = LocationFix(
            lat = location.latitude,
            lon = location.longitude,
            accuracy = location.accuracy,
            time = location.time,
            provider = location.provider.orEmpty()
        )
        if (!fix.isBetterThan(last)) return
        last = fix
        onFix(fix)
    }

    private fun granted(permission: String): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
            context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private companion object {
        const val MIN_TIME_MS = 2_000L
        const val MIN_DISTANCE_M = 1f
    }
}
