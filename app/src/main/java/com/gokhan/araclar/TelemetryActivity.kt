package com.gokhan.araclar

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.graphics.*
import android.hardware.Sensor
import android.location.Location
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.View
import android.widget.TextView
import java.util.Locale
import kotlin.math.*

class TelemetryActivity : Screen() {
    private class Point(val time: Long, val lat: Double, val lon: Double, val kmh: Double, val g: Double, val lateral: Double)

    private class Track(c: Context, val points: List<Point>) : View(c) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 8f }
        override fun onDraw(canvas: Canvas) {
            canvas.drawColor(CARD)
            if (points.size < 2) return
            val k = cos(Math.toRadians(points[0].lat))
            val xs = points.map { it.lon * k }
            val ys = points.map { it.lat }
            val minX = xs.min(); val minY = ys.min()
            val span = maxOf(xs.max() - minX, ys.max() - minY, 1e-5)
            val s = (minOf(width, height) - 20) / span
            fun px(i: Int) = (10 + (xs[i] - minX) * s).toFloat()
            fun py(i: Int) = (height - 10 - (ys[i] - minY) * s).toFloat()
            for (i in 1 until points.size) {
                paint.color = if (points[i].g > 0.35) Color.RED else if (points[i].g > 0.18) WARN else ACCENT
                canvas.drawLine(px(i - 1), py(i - 1), px(i), py(i), paint)
            }
        }
    }

    private lateinit var speed: TextView
    private lateinit var detail: TextView
    private lateinit var results: TextView
    private lateinit var track: Track
    private val points = ArrayList<Point>()
    private var recording = false
    private var kmh = 0.0
    private var last: Location? = null
    private val gravity = FloatArray(3)
    private var yaw = 0.0
    private var g = 0.0
    private var maxG = 0.0
    private var peakInterval = 0.0
    private var maxLat = 0.0
    private var startTime = 0.0
    private var armed = false
    private var best = 0.0
    private var braking = false
    private var brakeFrom = 0.0
    private var brakeDistance = 0.0
    private var lastBrake = ""

    private val sense by lazy {
        Sense(this) { e ->
            when (e.sensor.type) {
                Sensor.TYPE_GRAVITY -> e.values.copyInto(gravity, 0, 0, 3)
                Sensor.TYPE_LINEAR_ACCELERATION -> {
                    // Dikey bileşen çıkarılır: telefon nasıl durursa dursun yatay G kalır.
                    val n = sqrt(gravity.sumOf { (it * it).toDouble() })
                    if (n > 1) {
                        var v = 0.0; var sq = 0.0
                        for (i in 0..2) { v += e.values[i] * gravity[i] / n; sq += e.values[i] * e.values[i] }
                        g = g * 0.9 + sqrt(maxOf(0.0, sq - v * v)) / 9.81 * 0.1
                        maxG = maxOf(maxG, g); peakInterval = maxOf(peakInterval, g)
                    }
                }
                Sensor.TYPE_GYROSCOPE -> {
                    val n = sqrt(gravity.sumOf { (it * it).toDouble() })
                    if (n > 1) yaw = yaw * 0.9 + (0..2).sumOf { (e.values[it] * gravity[it]).toDouble() } / n * 0.1
                }
            }
        }
    }
    private val gps by lazy { Gps(this, ::onLocation) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title("Sürüş Telemetrisi")
        speed = big()
        detail = text("GPS bekleniyor…", 17f)
        results = text("", 17f, WARN)
        track = add(Track(this, points), 240)
        val r = row()
        button("Kaydı başlat / durdur", r) {
            recording = !recording
            if (recording) { points.clear(); maxG = 0.0; maxLat = 0.0; best = 0.0; lastBrake = ""; track.invalidate() }
            toast(if (recording) "Kayıt başladı" else "Kayıt durdu (${points.size} nokta)")
        }
        button("CSV kaydet", r) { save() }
        note("Telefonu araca sabitleyin ve sürerken dokunmayın. 0-100 ve fren mesafesi GPS'ten hesaplanır " +
            "(±0,5 s, birkaç metre). Kayıt yalnız bu ekran açıkken sürer. Hız sınırlarına uyun; testleri kapalı alanda yapın.")
    }

    private fun onLocation(l: Location) {
        val v = if (l.hasSpeed()) l.speed.toDouble() else 0.0
        val prev = last
        last = l
        val prevKmh = kmh
        kmh = v * 3.6
        val t = l.elapsedRealtimeNanos / 1e9
        val dt = if (prev == null) 0.0 else t - prev.elapsedRealtimeNanos / 1e9
        val accel = if (dt > 0) (kmh - prevKmh) / 3.6 / dt else 0.0
        val lateral = abs(v * yaw) / 9.81
        if (kmh > 10) maxLat = maxOf(maxLat, lateral)

        // 0-100
        if (kmh < 1.5) { armed = true; startTime = t }
        else if (armed && kmh >= 100 && prevKmh < 100 && dt > 0) {
            val cross = t - dt + dt * (100 - prevKmh) / (kmh - prevKmh)
            val time = cross - startTime
            if (best == 0.0 || time < best) best = time
            armed = false
        }
        // Fren mesafesi: sert yavaşlamanın başından durana kadar
        val step = v * dt
        if (!braking && accel < -2.5 && prevKmh > 30) {
            braking = true; brakeFrom = prevKmh; brakeDistance = (prevKmh / 3.6 + v) / 2 * dt
        } else if (braking) {
            brakeDistance += step
            if (kmh < 1.5) { lastBrake = "Fren %.0f → 0 km/s: %.1f m".format(brakeFrom, brakeDistance); braking = false }
            else if (accel > -0.5) braking = false
        }

        if (recording) {
            points.add(Point(l.time, l.latitude, l.longitude, kmh, peakInterval, lateral))
            track.invalidate()
        }
        peakInterval = 0.0
        speed.text = "%.0f km/s".format(kmh)
        detail.text = "Yatay G: %.2f  (en çok %.2f)\nViraj G: %.2f  (en çok %.2f)\nGPS doğruluğu: ±%.0f m%s"
            .format(g, maxG, lateral, maxLat, l.accuracy, if (recording) "\n● Kayıt: ${points.size} nokta" else "")
        results.text = listOf(if (best > 0) "En iyi 0-100: %.1f s".format(best) else "", lastBrake)
            .filter { it.isNotEmpty() }.joinToString("\n")
    }

    private fun save() {
        if (points.isEmpty()) return toast("Önce kayıt yapın")
        val name = "surus-${System.currentTimeMillis()}.csv"
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, "text/csv")
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
        }
        val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return toast("Kaydedilemedi")
        contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { w ->
            w.write("zaman_ms,enlem,boylam,hiz_kmh,yatay_g,viraj_g\n")
            for (p in points) w.write("%d,%.7f,%.7f,%.1f,%.3f,%.3f\n".format(Locale.US, p.time, p.lat, p.lon, p.kmh, p.g, p.lateral))
        }
        toast("İndirilenler/$name")
    }

    override fun onResume() {
        super.onResume()
        sense.start(Sensor.TYPE_GRAVITY)
        sense.start(Sensor.TYPE_LINEAR_ACCELERATION)
        sense.start(Sensor.TYPE_GYROSCOPE)
        autoNeed(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION) { gps.start(200) }
    }

    override fun onPause() {
        sense.stop(); gps.stop(); last = null
        super.onPause()
    }
}
