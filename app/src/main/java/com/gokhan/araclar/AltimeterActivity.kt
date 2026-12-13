package com.gokhan.araclar

import android.hardware.Sensor
import android.os.Bundle
import android.widget.TextView
import kotlin.math.roundToInt

class AltimeterActivity : Screen() {
    private lateinit var height: TextView
    private lateinit var detail: TextView
    private lateinit var weather: TextView
    private lateinit var graph: Graph
    private var p = 0.0
    private var zero = 0.0
    private var floorHeight = 3.0
    private val window = ArrayDeque<Pair<Double, Double>>()
    private var lastUi = 0.0
    private var logged = false

    private val sense by lazy {
        Sense(this) { e ->
            val raw = e.values[0].toDouble()
            p = if (p == 0.0) raw else p * 0.85 + raw * 0.15
            if (zero == 0.0) zero = p
            val t = e.timestamp / 1e9
            window.addLast(t to Geo.altitude(1013.25, raw))
            while (window.first().first < t - 2.5) window.removeFirst()
            if (!logged && window.size > 10) { logged = true; logWeather() }
            if (t - lastUi > 0.2) { lastUi = t; show() }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title("Barometre: Kat ve Rakım")
        height = big()
        detail = text("", 18f)
        graph = add(Graph(this, "Fark (m)"), 160)
        button("Burayı zemin kat / sıfır yap") { zero = p }
        val r = row()
        button("Kat yüksekliği −", r) { floorHeight = (floorHeight - 0.1).coerceAtLeast(2.4); show() }
        button("Kat yüksekliği +", r) { floorHeight = (floorHeight + 0.1).coerceAtMost(5.0); show() }
        weather = text("", 14f, WARN)
        note("Fark, sıfırladığınız noktaya göredir. Rakım standart deniz seviyesi basıncına göre hesaplanır; " +
            "hava durumu onlarca metre kaydırabilir. Kapalı, klimalı araçta basınç oynayabilir.")
    }

    private fun show() {
        val diff = Geo.altitude(zero, p)
        val speed = Geo.slope(window.toList())
        height.text = "%+.1f m".format(diff)
        detail.text = "Kat: %+d  (kat %.1f m)\nDikey hız: %+.2f m/s\nBasınç: %.2f hPa\nTahmini rakım: %.0f m"
            .format((diff / floorHeight).roundToInt(), floorHeight, if (kotlin.math.abs(speed) < 0.08) 0.0 else speed,
                p, Geo.altitude(1013.25, p))
        graph.push(diff.toFloat())
    }

    /** Her açılışta bir örnek saklar; 3 saat içindeki hızlı düşüşü bildirir. */
    private fun logWeather() {
        val prefs = getPreferences(MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val old = (prefs.getString("kayit", "") ?: "").split(";").mapNotNull {
            val f = it.split(",")
            if (f.size == 2) f[0].toLong() to f[1].toDouble() else null
        }.filter { now - it.first < 3 * 3600_000L }
        val first = old.firstOrNull()
        weather.text = if (first == null) "Hava eğilimi: bir süre sonra tekrar açın." else {
            val change = p - first.second
            val minutes = (now - first.first) / 60000
            "Son $minutes dakikada %+.1f hPa. ".format(change) +
                if (change < -2) "Hızlı basınç düşüşü: hava bozabilir (yer değiştirmediyseniz)." else "Ani düşüş yok."
        }
        prefs.edit().putString("kayit", (old + (now to p)).takeLast(100).joinToString(";") { "${it.first},${it.second}" }).apply()
    }

    override fun onResume() {
        super.onResume()
        if (!sense.start(Sensor.TYPE_PRESSURE)) toast("Bu cihazda barometre yok")
    }

    override fun onPause() { sense.stop(); super.onPause() }
}
