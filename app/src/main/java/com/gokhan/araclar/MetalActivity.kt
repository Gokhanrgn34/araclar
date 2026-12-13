package com.gokhan.araclar

import android.hardware.Sensor
import android.hardware.SensorManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.TextView
import kotlin.math.*

class MetalActivity : Screen() {
    private lateinit var value: TextView
    private lateinit var detail: TextView
    private lateinit var graph: Graph
    private var base = 0.0
    private var now = 0.0
    private var sound = true
    private var tone: ToneGenerator? = null
    private val recent = ArrayDeque<Double>()
    private var tick = 0
    private val handler = Handler(Looper.getMainLooper())

    private val sense by lazy {
        Sense(this) { e ->
            now = sqrt((e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2]).toDouble())
            if (base == 0.0) base = now
            recent.addLast(now)
            while (recent.size > 50) recent.removeFirst()
            if (++tick % 5 == 0) {
                val mean = recent.average()
                val flutter = sqrt(recent.sumOf { (it - mean).pow(2) } / recent.size)
                value.text = "%.0f µT".format(now)
                detail.text = "Sıfıra göre fark: %+.1f µT\nDalgalanma: %.2f µT".format(now - base, flutter)
                graph.push(abs(now - base).toFloat())
            }
        }
    }

    private val beeper = object : Runnable {
        override fun run() {
            val diff = abs(now - base)
            var wait = 200L
            if (sound && diff > 8) {
                tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 40)
                wait = (600 - diff * 8).toLong().coerceIn(70, 600)
            }
            handler.postDelayed(this, wait)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title("Metal ve Kablo Dedektörü")
        value = big()
        detail = text("", 18f)
        graph = add(Graph(this, "Fark (µT)"), 180)
        button("Sıfırla (metalden uzakta)") { base = now }
        button("Ses aç / kapat") { sound = !sound }
        note("Telefonun üst kenarını duvara yakın tutup yavaşça gezdirin. Demir ve çelik profil, vida, boru algılanır; " +
            "bakır/alüminyum algılanmaz. Akım çeken kablo yalnız zayıf iz bırakabilir. " +
            "Delmeden önce kablo yok sanmayın: güvenlik için gerçek dedektör kullanın ve sigortayı kapatın.")
    }

    override fun onResume() {
        super.onResume()
        tone = try { ToneGenerator(AudioManager.STREAM_MUSIC, 80) } catch (e: RuntimeException) { null }
        if (!sense.start(Sensor.TYPE_MAGNETIC_FIELD, SensorManager.SENSOR_DELAY_FASTEST)) toast("Manyetometre yok")
        handler.post(beeper)
    }

    override fun onPause() {
        sense.stop(); handler.removeCallbacks(beeper); tone?.release(); tone = null
        super.onPause()
    }
}
