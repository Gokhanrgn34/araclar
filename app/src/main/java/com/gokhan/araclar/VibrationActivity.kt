package com.gokhan.araclar

import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.Bundle
import android.widget.TextView
import kotlin.math.*

class VibrationActivity : Screen() {
    private val n = 1024
    private val x = DoubleArray(n)
    private val y = DoubleArray(n)
    private val z = DoubleArray(n)
    private val t = LongArray(n)
    private var count = 0
    private var frozen = false
    private val gravity = DoubleArray(3)
    private lateinit var peak: TextView
    private lateinit var detail: TextView
    private lateinit var level: TextView
    private lateinit var graph: Graph

    private val sense by lazy {
        Sense(this) { e ->
            for (i in 0..2) gravity[i] =
                if (gravity[i] == 0.0) e.values[i].toDouble() else gravity[i] * 0.98 + e.values[i] * 0.02
            if (frozen) return@Sense
            x[count] = e.values[0].toDouble(); y[count] = e.values[1].toDouble(); z[count] = e.values[2].toDouble()
            t[count] = e.timestamp
            if (++count == n) { analyse(); count = 0 }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title("Titreşim Analizörü")
        peak = big()
        detail = text("Ölçülüyor…", 16f)
        graph = add(Graph(this, "Spektrum (m/s²), 0 Hz → sağa"), 220)
        level = text("", 16f, ACCENT)
        button("Dondur / devam") { frozen = !frozen; count = 0 }
        note("Telefonu titreşen yüzeye sıkıca koyun veya sabitleyin. Baskın frekans ×60 = olası devir (d/dk). " +
            "Balanssızlık genellikle dönme frekansında belirgin tepe verir.")
    }

    private fun analyse() {
        val seconds = (t[n - 1] - t[0]) / 1e9
        if (seconds <= 0) return
        val rate = (n - 1) / seconds
        val s = Dsp.spectrum(listOf(x, y, z))
        val skip = ceil(2.0 * n / rate).toInt() // 2 Hz altı el hareketi
        var k = skip
        for (i in skip until s.size) if (s[i] > s[k]) k = i
        var sq = 0.0
        for (a in listOf(x, y, z)) { val m = a.average(); for (v in a) sq += (v - m) * (v - m) }
        val rms = sqrt(sq / n)
        val f = k * rate / n
        peak.text = "%.1f Hz".format(f)
        detail.text = "Devir karşılığı: %.0f d/dk\nTepe genliği: %.3f m/s²\nRMS titreşim: %.3f m/s²\nÖrnekleme: %.0f Hz (en çok %.0f Hz ölçülür)"
            .format(f * 60, s[k], rms, rate, rate / 2)
        graph.set(FloatArray(s.size) { if (it < skip) 0f else s[it].toFloat() })
        val pitch = Math.toDegrees(atan2(gravity[1], hypot(gravity[0], gravity[2])))
        val roll = Math.toDegrees(atan2(gravity[0], hypot(gravity[1], gravity[2])))
        level.text = "Yüzey eğimi: ileri-geri %.1f°, sağ-sol %.1f°".format(pitch, roll)
    }

    override fun onResume() {
        super.onResume()
        count = 0
        sense.start(Sensor.TYPE_ACCELEROMETER, SensorManager.SENSOR_DELAY_FASTEST)
    }

    override fun onPause() { sense.stop(); super.onPause() }
}
