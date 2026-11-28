package com.blink.randomcall.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.os.Looper
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

data class DeviceLocation(
    val latitude: Double,
    val longitude: Double
)

class DeviceLocationProvider(context: Context) {
    private val appContext = context.applicationContext
    private val client = LocationServices.getFusedLocationProviderClient(appContext)

    fun hasPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    @SuppressLint("MissingPermission")
    suspend fun currentLocation(): DeviceLocation? {
        if (!hasPermission()) return null

        val last = suspendCancellableCoroutine { cont ->
            client.lastLocation
                .addOnSuccessListener { location -> cont.resume(location) }
                .addOnFailureListener { cont.resume(null) }
        }
        if (last != null && last.accuracy <= 5_000f) {
            return last.toDeviceLocation()
        }

        return suspendCancellableCoroutine { cont ->
            val request = LocationRequest.Builder(Priority.PRIORITY_BALANCED_POWER_ACCURACY, 2_000L)
                .setMaxUpdates(1)
                .setDurationMillis(8_000L)
                .build()

            val callback = object : LocationCallback() {
                override fun onLocationResult(result: LocationResult) {
                    client.removeLocationUpdates(this)
                    if (cont.isActive) {
                        cont.resume(result.lastLocation?.toDeviceLocation())
                    }
                }
            }

            client.requestLocationUpdates(request, callback, Looper.getMainLooper())
                .addOnFailureListener {
                    if (cont.isActive) cont.resume(last?.toDeviceLocation())
                }

            cont.invokeOnCancellation {
                client.removeLocationUpdates(callback)
            }
        }
    }

    private fun Location.toDeviceLocation() = DeviceLocation(latitude, longitude)
}
