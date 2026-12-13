package com.gokhan.araclar

import kotlin.math.*

/** Android'e bağlı olmayan sinyal hesapları (birim testli). */
object Dsp {
    /** Yerinde radix-2 FFT. Uzunluk 2'nin kuvveti olmalı. */
    fun fft(re: DoubleArray, im: DoubleArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j or bit
            if (i < j) {
                var t = re[i]; re[i] = re[j]; re[j] = t
                t = im[i]; im[i] = im[j]; im[j] = t
            }
        }
        var len = 2
        while (len <= n) {
            val a = -2 * PI / len
            for (s in 0 until n step len) for (k in 0 until len / 2) {
                val wr = cos(a * k); val wi = sin(a * k)
                val x = s + k; val y = x + len / 2
                val tr = re[y] * wr - im[y] * wi
                val ti = re[y] * wi + im[y] * wr
                re[y] = re[x] - tr; im[y] = im[x] - ti
                re[x] += tr; im[x] += ti
            }
            len = len shl 1
        }
    }

    /** Üç eksenin birleşik genlik spektrumu (tepe genliği, giriş birimiyle). */
    fun spectrum(axes: List<DoubleArray>): DoubleArray {
        val n = axes[0].size
        val power = DoubleArray(n / 2)
        for (axis in axes) {
            val mean = axis.average()
            val re = DoubleArray(n) { (axis[it] - mean) * (0.5 - 0.5 * cos(2 * PI * it / n)) }
            val im = DoubleArray(n)
            fft(re, im)
            for (k in 0 until n / 2) power[k] += re[k] * re[k] + im[k] * im[k]
        }
        // Hann penceresinin kazancı 0.5 olduğundan ölçek 4/n.
        return DoubleArray(n / 2) { sqrt(power[it]) * 4 / n }
    }

    /** f0'dan f1'e taranan, pencerelenmiş kısa sinyal. */
    fun chirp(rate: Int, f0: Double, f1: Double, samples: Int) = DoubleArray(samples) {
        val t = it.toDouble() / rate
        val dur = samples.toDouble() / rate
        sin(2 * PI * (f0 * t + (f1 - f0) * t * t / (2 * dur))) * (0.5 - 0.5 * cos(2 * PI * it / (samples - 1)))
    }

    /** Çapraz ilintinin zarfı (dik bileşenle birlikte). */
    fun matched(signal: DoubleArray, ref: DoubleArray): DoubleArray {
        var n = 1
        while (n < signal.size + ref.size) n *= 2
        val ar = signal.copyOf(n); val ai = DoubleArray(n)
        val br = ref.copyOf(n); val bi = DoubleArray(n)
        fft(ar, ai); fft(br, bi)
        // Yalnız pozitif frekanslar tutulur: analitik sinyal = zarf.
        val cr = DoubleArray(n); val ci = DoubleArray(n)
        for (k in 1 until n / 2) {
            cr[k] = 2 * (ar[k] * br[k] + ai[k] * bi[k])
            ci[k] = -2 * (ai[k] * br[k] - ar[k] * bi[k])
        }
        fft(cr, ci) // eşlenik alınmış girişle ters dönüşüm
        return DoubleArray(signal.size) { hypot(cr[it], ci[it]) / n }
    }

    /**
     * Zarftan duvar mesafesi: en güçlü tepe doğrudan hoparlör→mikrofon yolu,
     * kör bölgeden sonraki en güçlü tepe yankıdır. Yankı yoksa null.
     */
    fun echoDistance(env: DoubleArray, rate: Int, maxMeters: Double = 6.0): Double? {
        var direct = 0
        for (i in env.indices) if (env[i] > env[direct]) direct = i
        val from = direct + (rate * 0.0025).toInt()
        val to = min(env.size, direct + (2 * maxMeters / 343.0 * rate).toInt())
        if (from >= to) return null
        var best = from
        // Uzak yankılar zayıfladığı için gecikmeyle ağırlıklandır.
        fun w(i: Int) = env[i] * sqrt((i - direct).toDouble())
        for (i in from until to) if (w(i) > w(best)) best = i
        val noise = (from until to).map { w(it) }.sorted()[(to - from) / 2]
        if (w(best) < noise * 3) return null
        return (best - direct).toDouble() / rate * 343.0 / 2
    }

    /** Schroeder geriye integraliyle RT60 (T20 × 3). Ölçülemezse null. */
    fun rt60(x: DoubleArray, rate: Int): Double? {
        var peak = 0
        for (i in x.indices) if (abs(x[i]) > abs(x[peak])) peak = i
        val block = rate / 100
        var noise = Double.MAX_VALUE
        var i = 0
        while (i + block <= x.size) {
            var e = 0.0
            for (k in i until i + block) e += x[k] * x[k]
            noise = min(noise, e / block); i += block
        }
        // Gürültü tabanına inilen yerde integrali kes.
        var end = peak
        while (end + block <= x.size) {
            var e = 0.0
            for (k in end until end + block) e += x[k] * x[k]
            if (e / block < noise * 4) break
            end += block
        }
        val curve = DoubleArray(end - peak)
        var sum = 0.0
        for (k in curve.indices.reversed()) { val v = x[peak + k]; sum += v * v; curve[k] = sum }
        if (curve.isEmpty() || curve[0] <= 0) return null
        fun cross(db: Double) = curve.indexOfFirst { 10 * log10(it / curve[0]) <= db }
        val a = cross(-5.0); val b = cross(-25.0)
        if (a < 0 || b <= a) return null
        return (b - a).toDouble() / rate * 3
    }
}

object Geo {
    /** İki nokta arası mesafe (m). */
    fun distance(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val p1 = Math.toRadians(lat1); val p2 = Math.toRadians(lat2)
        val dp = p2 - p1; val dl = Math.toRadians(lon2 - lon1)
        val a = sin(dp / 2).pow(2) + cos(p1) * cos(p2) * sin(dl / 2).pow(2)
        return 2 * 6371000.0 * asin(sqrt(a))
    }

    /** Kuzeyden saat yönünde yön (0..360). */
    fun bearing(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val p1 = Math.toRadians(lat1); val p2 = Math.toRadians(lat2)
        val dl = Math.toRadians(lon2 - lon1)
        val y = sin(dl) * cos(p2)
        val x = cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)
        return (Math.toDegrees(atan2(y, x)) + 360) % 360
    }

    /** Barometrik yükseklik (m), p0 referans basıncı. */
    fun altitude(p0: Double, p: Double) = 44330.0 * (1 - (p / p0).pow(1 / 5.255))

    /** Zaman (s) - değer çiftlerinin eğimi (değer/s). */
    fun slope(points: List<Pair<Double, Double>>): Double {
        if (points.size < 2) return 0.0
        val mt = points.sumOf { it.first } / points.size
        val mv = points.sumOf { it.second } / points.size
        var num = 0.0; var den = 0.0
        for ((t, v) in points) { num += (t - mt) * (v - mv); den += (t - mt) * (t - mt) }
        return if (den == 0.0) 0.0 else num / den
    }
}
