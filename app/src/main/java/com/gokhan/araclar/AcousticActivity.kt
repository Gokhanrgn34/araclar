package com.gokhan.araclar

import android.Manifest
import android.annotation.SuppressLint
import android.media.*
import android.os.Bundle
import android.widget.TextView

class AcousticActivity : Screen() {
    private val rate = 48000
    private lateinit var value: TextView
    private lateinit var detail: TextView
    private lateinit var graph: Graph
    @Volatile private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title("Ultrasonik Mesafe ve Akustik")
        value = big()
        detail = text("", 16f)
        graph = add(Graph(this, "Yankı zarfı (0 → 6 m)"), 200)
        button("Duvar mesafesini ölç") { run(::measureDistance) }
        button("Yankı süresi (RT60): basıp el çırpın") { run(::measureRoom) }
        note("Mesafe: telefonu duvara dik tutun, medya sesini açın, ortam sessiz olsun. Yaklaşık 0,5-4 m arası; " +
            "hoparlör ve mikrofon 18-20 kHz'i zayıf iletirse sonuç çıkmayabilir. Evcil hayvanlar bu sesi duyabilir.")
    }

    private fun run(job: () -> Unit) {
        need(Manifest.permission.RECORD_AUDIO) {
            if (busy) return@need
            busy = true
            detail.text = "Ölçülüyor…"
            Thread {
                try { job() } catch (e: Exception) { runOnUiThread { detail.text = "Ölçüm başarısız: ${e.message}" } }
                busy = false
            }.start()
        }
    }

    @SuppressLint("MissingPermission")
    private fun recorder(samples: Int): AudioRecord {
        val r = AudioRecord(MediaRecorder.AudioSource.UNPROCESSED, rate, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT, samples * 2)
        check(r.state == AudioRecord.STATE_INITIALIZED) { "Mikrofon açılamadı" }
        return r
    }

    private fun read(r: AudioRecord, out: ShortArray) {
        var n = 0
        while (n < out.size) {
            val k = r.read(out, n, out.size - n)
            check(k > 0) { "Mikrofon okunamadı" }
            n += k
        }
    }

    private fun measureDistance() {
        val ref = Dsp.chirp(rate, 18000.0, 20000.0, 480)
        val ping = ShortArray(rate / 2)
        for (i in ref.indices) ping[rate / 10 + i] = (ref[i] * 30000).toInt().toShort()
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(ping.size * 2).setTransferMode(AudioTrack.MODE_STATIC).build()
        track.write(ping, 0, ping.size)
        val results = ArrayList<Double>()
        var lastEnv = DoubleArray(0)
        val record = recorder(rate)
        try {
            repeat(7) {
                val data = ShortArray(rate * 6 / 10)
                record.startRecording()
                track.stop(); track.reloadStaticData(); track.play()
                read(record, data)
                record.stop()
                val env = Dsp.matched(DoubleArray(data.size) { data[it] / 32768.0 }, ref)
                Dsp.echoDistance(env, rate)?.let { results.add(it) }
                var direct = 0
                for (i in env.indices) if (env[i] > env[direct]) direct = i
                lastEnv = env.copyOfRange(direct, minOf(env.size, direct + rate * 35 / 1000))
            }
        } finally {
            record.release(); track.release()
        }
        results.sort()
        val median = results.getOrNull(results.size / 2)
        // Tutarlılık: ortancaya 15 cm'den yakın ölçüm sayısı
        val agree = if (median == null) 0 else results.count { kotlin.math.abs(it - median) < 0.15 }
        runOnUiThread {
            value.text = if (median != null && agree >= 4) "%.2f m".format(median) else "—"
            detail.text = if (median != null && agree >= 4) "7 ölçümün $agree tanesi uyumlu"
            else "Net yankı bulunamadı. Sesi açın, duvara dik tutun, tekrar deneyin."
            graph.set(FloatArray(lastEnv.size) { lastEnv[it].toFloat() })
        }
    }

    private fun measureRoom() {
        val record = recorder(rate * 4)
        val data = ShortArray(rate * 4)
        try {
            record.startRecording()
            read(record, data)
            record.stop()
        } finally { record.release() }
        val x = DoubleArray(data.size) { data[it] / 32768.0 }
        val loud = x.maxOf { kotlin.math.abs(it) } > 0.1
        val t = if (loud) Dsp.rt60(x, rate) else null
        runOnUiThread {
            value.text = if (t == null) "—" else "%.2f s".format(t)
            detail.text = when {
                !loud -> "Ses çok zayıf; daha kuvvetli el çırpın."
                t == null -> "Ölçülemedi; sessiz ortamda tekrar deneyin."
                t < 0.4 -> "RT60: kuru oda (stüdyo, dolu oda)"
                t < 0.8 -> "RT60: normal yaşam alanı"
                else -> "RT60: yankılı alan; perde, halı, panel yardımcı olur"
            }
            graph.set(FloatArray(400) { i ->
                var m = 0.0
                for (k in i * data.size / 400 until (i + 1) * data.size / 400) m = maxOf(m, kotlin.math.abs(x[k]))
                m.toFloat()
            })
        }
    }
}
