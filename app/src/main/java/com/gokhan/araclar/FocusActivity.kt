package com.gokhan.araclar

import android.Manifest
import android.graphics.*
import android.hardware.Sensor
import android.hardware.camera2.*
import android.os.Bundle
import android.view.*
import android.widget.FrameLayout
import android.widget.TextView

class FocusActivity : Screen() {
    private lateinit var cam: Cam
    private lateinit var preview: TextureView
    private lateinit var distance: TextView
    private lateinit var direction: TextView
    private var diopters = 0f
    private var shown = 0f
    private var scale = 1f
    private var head = 0f
    private var locked: Float? = null
    private var active = false
    private var opened = false
    private val sense by lazy {
        Sense(this) { e -> head = heading(e); showDirection() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        cam = Cam(this)
        scale = getPreferences(MODE_PRIVATE).getFloat("olcek", 1f)
        title("Odak Mesafe ve Yön")
        preview = TextureView(this)
        val frame = FrameLayout(this)
        frame.addView(preview, -1, -1)
        frame.addView(object : View(this) {
            val p = Paint().apply { color = WARN; strokeWidth = 4f; style = Paint.Style.STROKE }
            override fun onDraw(c: Canvas) {
                c.drawCircle(width / 2f, height / 2f, dp(24).toFloat(), p)
                c.drawLine(width / 2f - dp(40), height / 2f, width / 2f + dp(40), height / 2f, p)
                c.drawLine(width / 2f, height / 2f - dp(40), width / 2f, height / 2f + dp(40), p)
            }
        }, -1, -1)
        val w = resources.displayMetrics.widthPixels - dp(32)
        root.addView(frame, w, w * 4 / 3)
        distance = big()
        direction = text("Yön: —", 20f)
        val r = row()
        button("Yönü kilitle / aç", r) { locked = if (locked == null) head else null; showDirection() }
        button("1 m'de kalibre et", r) {
            if (diopters > 0.05f) {
                scale = diopters
                getPreferences(MODE_PRIVATE).edit().putFloat("olcek", scale).apply()
                toast("Kalibre edildi")
            } else toast("1 metredeki desenli bir hedefe nişan alın")
        }
        button("Kalibrasyonu sıfırla") { scale = 1f; getPreferences(MODE_PRIVATE).edit().remove("olcek").apply() }
        note("Mesafe, merceğin odaklandığı uzaklıktan okunur. Yakın mesafede (yaklaşık 3 m altı) anlamlıdır; " +
            "uzakta ∞ gösterir. Hedefte desen veya kenar olmalı. Kalibrasyon için tam 1 m'deki bir hedefe bakın.")
    }

    private fun showDirection() {
        val l = locked
        direction.text = "Yön: %.0f° %s".format(head, compassName(head)) + if (l == null) "" else {
            val d = ((head - l + 540) % 360) - 180
            "\nKilit: %.0f°  sapma %+.0f°".format(l, d)
        }
    }

    override fun onResume() {
        super.onResume()
        active = true
        sense.start(Sensor.TYPE_ROTATION_VECTOR)
        autoNeed(Manifest.permission.CAMERA) { startCamera() }
    }

    private fun startCamera() {
        if (preview.isAvailable) open() else preview.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(s: SurfaceTexture, w: Int, h: Int) { if (active) open() }
            override fun onSurfaceTextureSizeChanged(s: SurfaceTexture, w: Int, h: Int) {}
            override fun onSurfaceTextureDestroyed(s: SurfaceTexture) = true
            override fun onSurfaceTextureUpdated(s: SurfaceTexture) {}
        }
    }

    private fun open() {
        if (opened) return
        val texture = preview.surfaceTexture ?: return
        opened = true
        texture.setDefaultBufferSize(1440, 1080)
        cam.open(listOf(Surface(texture)), {
            it.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
        }, { result ->
            val d = result.get(CaptureResult.LENS_FOCUS_DISTANCE) ?: return@open
            diopters = d
            shown = if (shown == 0f) d else shown * 0.8f + d * 0.2f
            runOnUiThread {
                val m = scale / shown
                distance.text = when {
                    shown < 0.05f || m > 10 -> "∞"
                    m < 1 -> "%.0f cm".format(m * 100)
                    else -> "%.2f m".format(m)
                }
            }
        }) { msg -> runOnUiThread { toast(msg) } }
    }

    override fun onPause() {
        active = false; opened = false
        sense.stop(); cam.close()
        super.onPause()
    }
}
