package com.gokhan.araclar

import android.Manifest
import android.content.Context
import android.graphics.*
import android.hardware.camera2.*
import android.media.ImageReader
import android.os.Bundle
import android.util.Range
import android.view.View
import android.widget.TextView

class NightActivity : Screen() {
    private class Screen3x4(c: Context) : View(c) {
        @Volatile var bitmap: Bitmap? = null
        var rotation90 = 90
        private val m = Matrix()
        override fun onDraw(canvas: Canvas) {
            canvas.drawColor(Color.BLACK)
            val b = bitmap ?: return
            val s = width.toFloat() / b.height
            m.reset()
            m.postTranslate(-b.width / 2f, -b.height / 2f)
            m.postRotate(rotation90.toFloat())
            m.postScale(s, s)
            m.postTranslate(width / 2f, height / 2f)
            canvas.drawBitmap(b, m, null)
        }
    }

    private lateinit var cam: Cam
    private lateinit var view: Screen3x4
    private lateinit var status: TextView
    private var reader: ImageReader? = null
    @Volatile private var palette = 0
    @Volatile private var smooth = true
    private var gain = 0

    private val tables = arrayOf(
        IntArray(256) { Color.rgb(it / 6, it, it / 5) },
        IntArray(256) { Color.rgb(it, it, it) },
        IntArray(256) { // parlaklığa göre renk (gerçek ısı değildir)
            Color.rgb((it * 3 - 256).coerceIn(0, 255), (it * 3 - 512).coerceIn(0, 255),
                if (it < 128) (it * 3).coerceIn(0, 255) else (640 - it * 4).coerceIn(0, 255))
        }
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        cam = Cam(this)
        title("Gece Görüş")
        view = Screen3x4(this)
        view.rotation90 = cam.info?.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
        val w = resources.displayMetrics.widthPixels - dp(32)
        root.addView(view, w, w * 4 / 3)
        status = text("", 13f, DIM)
        val r = row()
        button("Renk", r) { palette = (palette + 1) % tables.size }
        button("Gürültü azaltma", r) { smooth = !smooth }
        button("Fotoğraf kaydet") { snapshot() }
        note("En yüksek ISO ve uzun pozlama ile görüntü güçlendirilir. Termal kamera değildir; tamamen karanlıkta " +
            "görmez. Telefonu sabit tutun.")
    }

    private fun start() {
        if (reader != null) return
        val info = cam.info ?: return toast("Kamera yok")
        val iso: Range<Int>? = info.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
        val exposure: Range<Long>? = info.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
        val manual = info.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
            ?.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR) == true
        val r = ImageReader.newInstance(640, 480, ImageFormat.YUV_420_888, 3)
        reader = r
        var acc = IntArray(0)
        val handler = cam.prepare()
        r.setOnImageAvailableListener({ rd ->
            val img = rd.acquireLatestImage() ?: return@setOnImageAvailableListener
            val w = img.width; val h = img.height
            val plane = img.planes[0]
            val buf = plane.buffer
            val line = ByteArray(plane.rowStride)
            if (acc.size != w * h) acc = IntArray(w * h) { -1 }
            val hist = IntArray(256)
            for (y in 0 until h) {
                buf.position(y * plane.rowStride)
                buf.get(line, 0, minOf(plane.rowStride, buf.remaining()))
                for (x in 0 until w) {
                    val v = (line[x * plane.pixelStride].toInt() and 255) shl 4
                    val i = y * w + x
                    acc[i] = if (acc[i] < 0 || !smooth) v else (acc[i] * 3 + v) shr 2
                    hist[acc[i] shr 4]++
                }
            }
            img.close()
            // En parlak %1'i beyaza, en koyu %1'i siyaha çek.
            var low = 0; var sum = 0
            while (low < 255 && sum + hist[low] < w * h / 100) sum += hist[low++]
            var high = 255; sum = 0
            while (high > low && sum + hist[high] < w * h / 100) sum += hist[high--]
            val span = maxOf(24, high - low)
            gain = 255 / span
            val table = tables[palette]
            val lut = IntArray(4096) { table[((it - low * 16) * 255 / (span * 16)).coerceIn(0, 255)] }
            val pixels = IntArray(w * h) { lut[acc[it]] }
            view.bitmap = Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
            view.postInvalidate()
        }, handler)
        cam.open(listOf(r.surface), { b ->
            if (manual && iso != null && exposure != null) {
                b.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
                b.set(CaptureRequest.SENSOR_SENSITIVITY, iso.upper)
                val ns = exposure.clamp(100_000_000L)
                b.set(CaptureRequest.SENSOR_EXPOSURE_TIME, ns)
                b.set(CaptureRequest.SENSOR_FRAME_DURATION, ns)
                runOnUiThread { status.text = "ISO ${iso.upper}, pozlama ${ns / 1_000_000} ms" }
            } else {
                info.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)?.let {
                    b.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, it.upper)
                }
                runOnUiThread { status.text = "Otomatik pozlama (elle ayar desteklenmiyor)" }
            }
        }) { msg -> runOnUiThread { toast(msg) } }
    }

    private fun snapshot() {
        val b = view.bitmap ?: return
        val rotated = Bitmap.createBitmap(b, 0, 0, b.width, b.height,
            Matrix().apply { postRotate(view.rotation90.toFloat()) }, true)
        val values = android.content.ContentValues().apply {
            put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, "gece-${System.currentTimeMillis()}.jpg")
            put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
        }
        val uri = contentResolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: return toast("Kaydedilemedi")
        contentResolver.openOutputStream(uri)?.use { rotated.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        toast("Galeriye kaydedildi")
    }

    override fun onResume() {
        super.onResume()
        autoNeed(Manifest.permission.CAMERA) { start() }
    }

    override fun onPause() {
        cam.close(); reader?.close(); reader = null
        super.onPause()
    }
}
