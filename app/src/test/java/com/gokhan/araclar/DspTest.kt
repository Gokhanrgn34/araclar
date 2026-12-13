package com.gokhan.araclar

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*
import kotlin.random.Random

class DspTest {
    @Test fun spectrumFindsFrequencyAndAmplitude() {
        val x = DoubleArray(1024) { 2.0 * sin(2 * PI * 50 * it / 512.0) + 9.81 }
        val s = Dsp.spectrum(listOf(x))
        val k = (1 until s.size).maxByOrNull { s[it] }!!
        assertEquals(50.0, k * 512.0 / 1024, 0.6)
        assertEquals(2.0, s[k], 0.1)
    }

    @Test fun echoDistanceFindsWall() {
        val rate = 48000
        val ref = Dsp.chirp(rate, 18000.0, 20000.0, 480)
        val x = DoubleArray(8000)
        val delay = (2 * 1.5 / 343.0 * rate).roundToInt()
        for (i in ref.indices) { x[1000 + i] += ref[i]; x[1000 + delay + i] += 0.2 * ref[i] }
        assertEquals(1.5, Dsp.echoDistance(Dsp.matched(x, ref), rate)!!, 0.05)
    }

    @Test fun rt60OfKnownDecay() {
        val rate = 16000
        val r = Random(1)
        val x = DoubleArray(rate * 3) {
            val t = it / rate.toDouble() - 0.2
            val env = if (t < 0) 0.0 else 10.0.pow(-3 * t / 0.6)
            (r.nextDouble() - 0.5) * (env + 0.0002)
        }
        assertEquals(0.6, Dsp.rt60(x, rate)!!, 0.1)
    }

    @Test fun geo() {
        assertEquals(111195.0, Geo.distance(0.0, 0.0, 1.0, 0.0), 100.0)
        assertEquals(90.0, Geo.bearing(0.0, 0.0, 0.0, 1.0), 0.01)
        assertEquals(8.3, Geo.altitude(1013.25, 1012.25), 0.3)
        assertEquals(2.0, Geo.slope(listOf(0.0 to 1.0, 1.0 to 3.0, 2.0 to 5.0)), 1e-9)
    }
}
