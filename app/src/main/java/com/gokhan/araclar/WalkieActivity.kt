package com.gokhan.araclar

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.bluetooth.BluetoothManager
import android.hardware.Sensor
import android.location.Location
import android.media.*
import android.os.Bundle
import android.view.MotionEvent
import android.widget.Button
import android.widget.TextView
import java.nio.ByteBuffer
import java.util.concurrent.LinkedBlockingQueue

class WalkieActivity : Screen() {
    private val rate = 16000
    private lateinit var status: TextView
    private lateinit var peer: TextView
    private lateinit var arrow: Arrow
    private lateinit var talk: Button
    private var link: Link? = null
    @Volatile private var talking = false
    private var here: Location? = null
    private var there: Pair<Double, Double>? = null
    private var head = 0f
    private var player: AudioTrack? = null
    private val queue = LinkedBlockingQueue<ByteArray>(50)
    @Volatile private var alive = true
    private var sentAt = 0L

    private val sense by lazy { Sense(this) { head = heading(it); show() } }
    private val gps by lazy {
        Gps(this) { l ->
            here = l
            val now = System.currentTimeMillis()
            if (now - sentAt > 4000) {
                sentAt = now
                val data = ByteBuffer.allocate(16).putDouble(l.latitude).putDouble(l.longitude).array()
                val current = link
                Thread { current?.send(2, data) }.start()
            }
            show()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title("Çevrimdışı Telsiz")
        status = text("Bağlantı türünü seçin", 17f, WARN)
        button("Wi-Fi / erişim noktası") {
            connect { try { WifiLink(::receive, ::say) } catch (e: Exception) { say("Wi-Fi açılamadı: ${e.message}"); null } }
        }
        val r = row()
        button("Bluetooth: bekle", r) { bluetooth(false) }
        button("Bluetooth: bağlan", r) { bluetooth(true) }
        talk = button("BAS ve KONUŞ") {}
        talk.textSize = 26f
        talk.minHeight = dp(140)
        talk.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> startTalking()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> talking = false
            }
            true
        }
        peer = text("Karşı tarafın konumu: —", 17f)
        arrow = add(Arrow(this), 180)
        note("Wi-Fi: bir telefon erişim noktası açar, diğeri ona bağlanır (internet gerekmez; menzil genelde onlarca metre). " +
            "Bluetooth: önce telefonları ayarlardan eşleştirin, biri “bekle”, diğeri “bağlan”. Konvoy gibi uzun mesafelere yetmez. " +
            "Ekran açık kaldığı sürece çalışır. Ses şifrelenmez (Wi-Fi modunda).")
    }

    private fun say(s: String) { runOnUiThread { status.text = s } }

    private fun connect(make: () -> Link?) {
        need(Manifest.permission.RECORD_AUDIO, Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION) {
            link?.close()
            link = make()
            gps.start(2000)
        }
    }

    private fun bluetooth(dial: Boolean) {
        need(Manifest.permission.BLUETOOTH_CONNECT) {
            val adapter = getSystemService(BluetoothManager::class.java).adapter
            if (adapter == null || !adapter.isEnabled) return@need toast("Bluetooth'u açın")
            if (!dial) connect { BtLink(adapter, null, ::receive, ::say) } else {
                val devices = adapter.bondedDevices.toList()
                if (devices.isEmpty()) return@need toast("Önce telefonları eşleştirin")
                AlertDialog.Builder(this).setTitle("Diğer telefon")
                    .setItems(devices.map { it.name ?: it.address }.toTypedArray()) { _, i ->
                        connect { BtLink(adapter, devices[i], ::receive, ::say) }
                    }.show()
            }
        }
    }

    private fun receive(type: Int, data: ByteArray) {
        if (type == 1) queue.offer(data)
        else if (type == 2 && data.size == 16) {
            val b = ByteBuffer.wrap(data)
            val p = b.double to b.double
            runOnUiThread { there = p; show() }
        }
    }

    @SuppressLint("MissingPermission")
    private fun startTalking() {
        val current = link ?: return toast("Önce bağlanın")
        if (talking || !granted(Manifest.permission.RECORD_AUDIO)) return
        talking = true
        talk.text = "KONUŞUYORSUNUZ"
        Thread {
            val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val rec = AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, rate, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, maxOf(min, 6400))
            if (rec.state == AudioRecord.STATE_INITIALIZED) {
                rec.startRecording()
                val frame = ByteArray(640) // 20 ms
                while (talking && alive) {
                    val n = rec.read(frame, 0, frame.size)
                    if (n <= 0) break
                    current.send(1, frame.copyOf(n))
                }
                rec.stop()
            } else say("Mikrofon açılamadı")
            rec.release()
            talking = false
            runOnUiThread { talk.text = "BAS ve KONUŞ" }
        }.start()
    }

    private fun show() {
        val h = here
        val t = there
        if (h == null || t == null) return
        val d = Geo.distance(h.latitude, h.longitude, t.first, t.second)
        peer.text = "Karşı taraf: %.0f m uzakta".format(d)
        arrow.angle = (Geo.bearing(h.latitude, h.longitude, t.first, t.second) - head - declination(h)).toFloat()
    }

    override fun onResume() {
        super.onResume()
        sense.start(Sensor.TYPE_ROTATION_VECTOR)
        if (link != null) gps.start(2000)
    }

    override fun onPause() {
        talking = false
        sense.stop(); gps.stop()
        super.onPause()
    }

    override fun onStart() {
        super.onStart()
        alive = true
        val min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(maxOf(min, 3200)).build()
        player = track
        track.play()
        Thread {
            try {
                while (alive) {
                    val b = queue.poll(100, java.util.concurrent.TimeUnit.MILLISECONDS) ?: continue
                    if (!talking) track.write(b, 0, b.size)
                }
            } catch (e: IllegalStateException) { }
            track.release()
        }.start()
    }

    override fun onStop() {
        alive = false
        player = null
        super.onStop()
    }

    override fun onDestroy() {
        link?.close(); link = null
        super.onDestroy()
    }
}
