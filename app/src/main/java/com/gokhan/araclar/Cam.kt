package com.gokhan.araclar

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.camera2.*
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface

/** Arka kamerayı verilen yüzeylere açan sade Camera2 sarmalayıcısı. */
class Cam(context: Context) {
    private val manager = context.getSystemService(CameraManager::class.java)
    private var device: CameraDevice? = null
    private var thread: HandlerThread? = null
    var handler: Handler? = null
        private set

    val id: String? = manager.cameraIdList.firstOrNull {
        manager.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
    }
    val info: CameraCharacteristics? = id?.let { manager.getCameraCharacteristics(it) }

    fun prepare(): Handler {
        handler?.let { return it }
        val t = HandlerThread("kamera").apply { start() }
        thread = t
        return Handler(t.looper).also { handler = it }
    }

    @SuppressLint("MissingPermission")
    fun open(
        surfaces: List<Surface>,
        setup: (CaptureRequest.Builder) -> Unit,
        onResult: (TotalCaptureResult) -> Unit = {},
        onError: (String) -> Unit
    ) {
        val cameraId = id ?: return onError("Arka kamera bulunamadı")
        val h = prepare()
        try {
            manager.openCamera(cameraId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    device = camera
                    val session = object : CameraCaptureSession.StateCallback() {
                        override fun onConfigured(s: CameraCaptureSession) {
                            try {
                                val b = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
                                surfaces.forEach { b.addTarget(it) }
                                setup(b)
                                s.setRepeatingRequest(b.build(), object : CameraCaptureSession.CaptureCallback() {
                                    override fun onCaptureCompleted(
                                        session: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult
                                    ) = onResult(result)
                                }, h)
                            } catch (e: Exception) {
                                onError("Kamera: ${e.message}")
                            }
                        }

                        override fun onConfigureFailed(s: CameraCaptureSession) = onError("Kamera ayarlanamadı")
                    }
                    try {
                        camera.createCaptureSession(SessionConfiguration(
                            SessionConfiguration.SESSION_REGULAR, surfaces.map { OutputConfiguration(it) },
                            { h.post(it) }, session))
                    } catch (e: Exception) {
                        onError("Kamera: ${e.message}")
                    }
                }

                override fun onDisconnected(camera: CameraDevice) = camera.close()
                override fun onError(camera: CameraDevice, error: Int) {
                    camera.close(); onError("Kamera hatası $error")
                }
            }, h)
        } catch (e: Exception) {
            onError("Kamera açılamadı: ${e.message}")
        }
    }

    fun close() {
        // Önce iş parçacığı biter; böylece kare işlenirken okuyucu kapatılmaz.
        thread?.quitSafely()
        thread?.join(1500)
        thread = null; handler = null
        device?.close(); device = null
    }
}
