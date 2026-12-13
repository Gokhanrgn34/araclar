package com.gokhan.araclar

import android.Manifest
import android.annotation.SuppressLint
import android.app.*
import android.bluetooth.BluetoothDevice
import android.content.*
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.location.Location
import android.location.LocationManager
import android.os.*

object ParkStore {
    fun prefs(c: Context): SharedPreferences = c.getSharedPreferences("park", Context.MODE_PRIVATE)

    fun save(c: Context, l: Location?, pressure: Float) {
        val e = prefs(c).edit().putLong("zaman", System.currentTimeMillis()).putFloat("basinc", pressure)
        if (l != null) e.putString("enlem", l.latitude.toString()).putString("boylam", l.longitude.toString())
            .putFloat("dogruluk", l.accuracy)
        else e.remove("enlem").remove("boylam")
        e.apply()
    }
}

/** Seçilen araç Bluetooth'u koparsa park yerini kaydeden servisi başlatır. */
class CarReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != BluetoothDevice.ACTION_ACL_DISCONNECTED) return
        val device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java) ?: return
        if (device.address != ParkStore.prefs(context).getString("arac", null)) return
        try {
            context.startForegroundService(Intent(context, ParkService::class.java))
        } catch (e: Exception) {
            ParkStore.prefs(context).edit().putString("hata", "Otomatik kayıt başlatılamadı: ${e.message}").apply()
        }
    }
}

class ParkService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("park", "Park yeri", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(this, 0, Intent(this, ParkingActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        fun note(s: String) = Notification.Builder(this, "park").setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("Park yeri").setContentText(s).setContentIntent(open).build()
        try {
            startForeground(1, note("Konum alınıyor…"), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        } catch (e: Exception) {
            ParkStore.prefs(this).edit().putString("hata", "Arka plan konum izni gerekli").apply()
            stopSelf(); return START_NOT_STICKY
        }
        capture { ok ->
            stopForeground(STOP_FOREGROUND_REMOVE)
            nm.notify(2, note(if (ok) "Aracınızın yeri kaydedildi" else "Konum alınamadı (kapalı alan?)"))
            stopSelf()
        }
        return START_NOT_STICKY
    }

    @SuppressLint("MissingPermission")
    private fun capture(done: (Boolean) -> Unit) {
        var pressure = 0f
        val sense = Sense(this) { pressure = it.values[0] }
        sense.start(Sensor.TYPE_PRESSURE)
        val lm = getSystemService(LocationManager::class.java)
        fun finish(l: Location?) {
            sense.stop()
            val best = l ?: lm.getLastKnownLocation(LocationManager.FUSED_PROVIDER)
            ParkStore.save(this, best, pressure)
            done(best != null)
        }
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            sense.stop(); done(false); return
        }
        val cancel = CancellationSignal()
        var finished = false
        val handler = Handler(Looper.getMainLooper())
        handler.postDelayed({
            if (!finished) { finished = true; cancel.cancel(); finish(null) }
        }, 20_000)
        lm.getCurrentLocation(LocationManager.FUSED_PROVIDER, cancel, mainExecutor) {
            if (!finished) { finished = true; finish(it) }
        }
    }
}
