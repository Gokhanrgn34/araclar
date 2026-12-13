package com.gokhan.araclar

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.*
import android.hardware.camera2.*
import android.media.ImageReader
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.*
import android.widget.EditText
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

class OcrActivity : Screen() {
    private lateinit var cam: Cam
    private lateinit var preview: TextureView
    private lateinit var output: EditText
    private var reader: ImageReader? = null
    private var active = false
    @Volatile private var wanted = false
    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        cam = Cam(this)
        title("Metin ve Plaka Okuyucu")
        preview = TextureView(this)
        val w = (resources.displayMetrics.widthPixels - dp(32)) * 3 / 4
        root.addView(preview, w, w * 4 / 3)
        button("Tara") { wanted = true }
        output = EditText(this).apply { hint = "Okunan metin"; setTextColor(FG); setHintTextColor(DIM) }
        root.addView(output, -1, -2)
        val r = row()
        button("Kopyala", r) { copy(output.text.toString()) }
        button("Paylaş", r) {
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, output.text.toString()), "Paylaş"))
        }
        val tr = row()
        button("İngilizce → Türkçe", tr) { translate("en", "tr") }
        button("Türkçe → İngilizce", tr) { translate("tr", "en") }
        note("Okuma telefonda yapılır. Çeviri modeli ilk kullanımda internetten indirilir (yaklaşık 30 MB).")
    }

    private fun copy(s: String) {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("metin", s))
        toast("Kopyalandı")
    }

    private fun translate(from: String, to: String) {
        val source = output.text.toString()
        if (source.isBlank()) return toast("Önce tarayın")
        val t = Translation.getClient(TranslatorOptions.Builder().setSourceLanguage(from).setTargetLanguage(to).build())
        toast("Çevriliyor…")
        t.downloadModelIfNeeded(DownloadConditions.Builder().build())
            .onSuccessTask { t.translate(source) }
            .addOnSuccessListener { output.setText(it) }
            .addOnFailureListener { toast("Çeviri olmadı: ${it.message}") }
            .addOnCompleteListener { t.close() }
    }

    private fun recognize(bitmap: Bitmap) {
        val rotation = cam.info?.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
        recognizer.process(InputImage.fromBitmap(bitmap, rotation))
            .addOnSuccessListener {
                if (it.text.isBlank()) toast("Metin bulunamadı") else {
                    output.setText(it.text)
                    copy(it.text)
                    getSystemService(Vibrator::class.java)
                        .vibrate(VibrationEffect.createOneShot(80, VibrationEffect.DEFAULT_AMPLITUDE))
                }
            }
            .addOnFailureListener { toast("Okunamadı: ${it.message}") }
    }

    private fun open() {
        val texture = preview.surfaceTexture ?: return
        if (reader != null) return
        texture.setDefaultBufferSize(1440, 1080)
        val r = ImageReader.newInstance(1920, 1440, ImageFormat.JPEG, 2)
        reader = r
        val handler = cam.prepare()
        r.setOnImageAvailableListener({ rd ->
            val img = rd.acquireLatestImage() ?: return@setOnImageAvailableListener
            if (wanted) {
                wanted = false
                val buf = img.planes[0].buffer
                val bytes = ByteArray(buf.remaining()).also { buf.get(it) }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.let { b -> runOnUiThread { recognize(b) } }
            }
            img.close()
        }, handler)
        cam.open(listOf(Surface(texture), r.surface), {
            it.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
            it.set(CaptureRequest.JPEG_ORIENTATION, 0)
        }) { msg -> runOnUiThread { toast(msg) } }
    }

    override fun onResume() {
        super.onResume()
        active = true
        autoNeed(Manifest.permission.CAMERA) {
            if (preview.isAvailable) open() else preview.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(s: SurfaceTexture, w: Int, h: Int) { if (active) open() }
                override fun onSurfaceTextureSizeChanged(s: SurfaceTexture, w: Int, h: Int) {}
                override fun onSurfaceTextureDestroyed(s: SurfaceTexture) = true
                override fun onSurfaceTextureUpdated(s: SurfaceTexture) {}
            }
        }
    }

    override fun onPause() {
        active = false
        cam.close(); reader?.close(); reader = null
        super.onPause()
    }
}
