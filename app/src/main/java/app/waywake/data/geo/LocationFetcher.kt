// SPDX-License-Identifier: AGPL-3.0-or-later
package app.waywake.data.geo

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import app.waywake.WayWakeApp
import app.waywake.model.LocationSample

/**
 * Pure-FOSS one-shot current-location fetcher using Android OS [LocationManager]
 * (no proprietary Google Play Services). Works even when no alarm preset is active.
 */
object LocationFetcher {

    @SuppressLint("MissingPermission")
    fun fetchCurrentLocation(context: Context, onResult: (LocationSample?) -> Unit) {
        val appContext = context.applicationContext

        if (!hasLocationPermission(appContext)) {
            onResult(null)
            return
        }

        var delivered = false
        fun deliver(location: Location?) {
            if (delivered) return
            delivered = true
            val sample = location?.let { toSample(it) }
            if (sample != null) {
                val repo = WayWakeApp.from(appContext).repository
                repo.updateLiveState {
                    it.copy(lastLocation = sample)
                }
                // Keep live distances fresh even when 0 alarms are active
                repo.refreshDistancesForLocation(sample)
            }
            onResult(sample)
        }

        val locationManager = try {
            appContext.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        } catch (_: Exception) {
            deliver(null)
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val provider = pickBestProvider(locationManager)
            if (provider != null) {
                try {
                    val cancelSignal = CancellationSignal()
                    locationManager.getCurrentLocation(
                        provider,
                        cancelSignal,
                        ContextCompat.getMainExecutor(appContext)
                    ) { location ->
                        if (location != null) {
                            deliver(location)
                        } else {
                            deliver(getFreshestLastKnown(locationManager))
                        }
                    }
                    return
                } catch (_: SecurityException) {
                    // Fall through to last-known fallback
                } catch (_: IllegalArgumentException) {
                    // Fall through to last-known fallback
                } catch (_: Exception) {
                    // Fall through to last-known fallback
                }
            }
        }

        deliver(getFreshestLastKnown(locationManager))
    }

    private fun pickBestProvider(locationManager: LocationManager): String? {
        return try {
            val all = locationManager.allProviders
            when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    all.contains(LocationManager.FUSED_PROVIDER) -> LocationManager.FUSED_PROVIDER
                locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
                locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
                all.contains(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
                all.contains(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    @SuppressLint("MissingPermission")
    private fun getFreshestLastKnown(locationManager: LocationManager): Location? {
        val candidates = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            candidates += LocationManager.FUSED_PROVIDER
        }
        candidates += LocationManager.GPS_PROVIDER
        candidates += LocationManager.NETWORK_PROVIDER

        return candidates.mapNotNull { provider ->
            try {
                locationManager.getLastKnownLocation(provider)
            } catch (_: SecurityException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            } catch (_: Exception) {
                null
            }
        }.maxByOrNull { it.time }
    }

    private fun toSample(location: Location): LocationSample {
        return LocationSample(
            latitude = location.latitude,
            longitude = location.longitude,
            accuracyMeters = if (location.hasAccuracy()) location.accuracy else 100f,
            speedMps = if (location.hasSpeed()) location.speed else 0f,
            timestampMs = if (location.time > 0L) location.time else System.currentTimeMillis(),
            altitudeMeters = if (location.hasAltitude()) location.altitude else null
        )
    }

    private fun hasLocationPermission(context: Context): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }
}
