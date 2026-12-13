package com.gokhan.araclar

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.*
import android.location.*
import android.os.Looper

/** Sensör dinleyicilerini açıp kapatan küçük yardımcı. */
class Sense(c: Context, private val on: (SensorEvent) -> Unit) : SensorEventListener {
    private val sm = c.getSystemService(SensorManager::class.java)

    fun start(type: Int, delay: Int = SensorManager.SENSOR_DELAY_GAME): Boolean {
        val s = sm.getDefaultSensor(type) ?: return false
        return sm.registerListener(this, s, delay)
    }

    fun stop() = sm.unregisterListener(this)
    override fun onSensorChanged(e: SensorEvent) = on(e)
    override fun onAccuracyChanged(s: Sensor?, a: Int) {}
}

/** Dönüş vektöründen pusula yönü (0..360, manyetik kuzey). */
fun heading(e: SensorEvent): Float {
    val r = FloatArray(9)
    SensorManager.getRotationMatrixFromVector(r, e.values)
    val o = FloatArray(3)
    // Telefon dik tutuluyorsa kameranın baktığı yönü, düz tutuluyorsa üst kenarı esas al.
    if (kotlin.math.abs(r[8]) < 0.7f) {
        val remapped = FloatArray(9)
        SensorManager.remapCoordinateSystem(r, SensorManager.AXIS_X, SensorManager.AXIS_Z, remapped)
        SensorManager.getOrientation(remapped, o)
    } else SensorManager.getOrientation(r, o)
    return ((Math.toDegrees(o[0].toDouble()) + 360) % 360).toFloat()
}

fun declination(l: Location) = GeomagneticField(
    l.latitude.toFloat(), l.longitude.toFloat(), l.altitude.toFloat(), System.currentTimeMillis()
).declination

fun compassName(d: Float) =
    listOf("K", "KD", "D", "GD", "G", "GB", "B", "KB")[(((d + 22.5f) % 360) / 45).toInt()]

/** GPS güncellemeleri; konum izni çağırandan önce alınmış olmalı. */
class Gps(c: Context, private val on: (Location) -> Unit) : LocationListener {
    private val lm = c.getSystemService(LocationManager::class.java)

    @SuppressLint("MissingPermission")
    fun start(ms: Long = 500) {
        if (!lm.allProviders.contains(LocationManager.GPS_PROVIDER)) return
        lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, ms, 0f, this, Looper.getMainLooper())
    }

    fun stop() = lm.removeUpdates(this)
    override fun onLocationChanged(location: Location) = on(location)
    override fun onProviderDisabled(provider: String) {}
    override fun onProviderEnabled(provider: String) {}
}
