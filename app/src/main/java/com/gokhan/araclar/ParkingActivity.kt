package com.gokhan.araclar

import android.Manifest
import android.app.AlertDialog
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.hardware.Sensor
import android.location.Location
import android.net.Uri
import android.os.Bundle
import android.widget.TextView
import java.util.Date
import kotlin.math.roundToInt

class ParkingActivity : Screen() {
    private lateinit var info: TextView
    private lateinit var away: TextView
    private lateinit var car: TextView
    private lateinit var arrow: Arrow
    private var here: Location? = null
    private var pressure = 0f
    private var head = 0f

    private val sense by lazy {
        Sense(this) { e ->
            if (e.sensor.type == Sensor.TYPE_PRESSURE) pressure = e.values[0] else head = heading(e)
            show()
        }
    }
    private val gps by lazy { Gps(this) { here = it; show() } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title("Park Yeri Bulucu")
        away = big()
        arrow = add(Arrow(this), 220)
        info = text("", 17f)
        button("Şimdi buraya park ettim") {
            ParkStore.save(this, here, pressure)
            toast(if (here == null) "GPS yok: yalnız basınç kaydedildi" else "Kaydedildi")
            show()
        }
        button("Haritada aç") {
            val p = ParkStore.prefs(this)
            val lat = p.getString("enlem", null)
            val lon = p.getString("boylam", null)
            if (lat == null) toast("Kayıtlı konum yok") else try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:$lat,$lon?q=$lat,$lon(Arabam)")))
            } catch (e: Exception) { toast("Harita uygulaması bulunamadı") }
        }
        car = text("", 15f, ACCENT)
        button("Aracın Bluetooth'unu seç (otomatik kayıt)") {
            need(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.POST_NOTIFICATIONS) { pickCar() }
        }
        button("Arka planda konum izni ver") {
            need(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION) {
                if (granted(Manifest.permission.ACCESS_BACKGROUND_LOCATION)) toast("İzin zaten verilmiş")
                else requestPermissions(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION), 2)
            }
        }
        note("Otomatik kayıt için: araç Bluetooth'unu seçin, konum iznini “Her zaman” yapın, HyperOS'ta pil tasarrufunu " +
            "“Kısıtlama yok” ve Otomatik başlatmayı açık yapın. Kat farkı basınçtan hesaplanır; saatler sonra hava " +
            "değişirse 1-2 kat sapabilir. Kapalı otoparkta GPS son görülen noktada kalabilir.")
    }

    private fun pickCar() {
        val adapter = getSystemService(BluetoothManager::class.java).adapter ?: return toast("Bluetooth yok")
        val devices = try { adapter.bondedDevices.toList() } catch (e: SecurityException) { emptyList() }
        if (devices.isEmpty()) return toast("Eşleşmiş cihaz yok (Bluetooth açık mı?)")
        AlertDialog.Builder(this).setTitle("Aracınız hangisi?")
            .setItems(devices.map { it.name ?: it.address }.toTypedArray()) { _, i ->
                ParkStore.prefs(this).edit().putString("arac", devices[i].address)
                    .putString("aracAd", devices[i].name ?: devices[i].address).apply()
                show()
            }.show()
    }

    private fun show() {
        val p = ParkStore.prefs(this)
        val time = p.getLong("zaman", 0)
        car.text = "Araç Bluetooth: ${p.getString("aracAd", "seçilmedi")}\n" +
            (p.getString("hata", null) ?: "")
        if (time == 0L) { info.text = "Henüz park kaydı yok."; away.text = "—"; arrow.angle = null; return }
        val lines = StringBuilder("Kayıt: %s".format(java.text.DateFormat.getDateTimeInstance().format(Date(time))))
        val saved = p.getFloat("basinc", 0f)
        if (saved > 0 && pressure > 0) {
            val dh = Geo.altitude(pressure.toDouble(), saved.toDouble())
            val floors = (dh / 3.0).roundToInt()
            lines.append(
                if (floors == 0) "\nAraç sizinle aynı katta görünüyor"
                else "\nAraç yaklaşık ${kotlin.math.abs(floors)} kat ${if (floors > 0) "yukarıda" else "aşağıda"}"
            )
        }
        val lat = p.getString("enlem", null)?.toDouble()
        val lon = p.getString("boylam", null)?.toDouble()
        val h = here
        if (lat != null && lon != null && h != null) {
            val d = Geo.distance(h.latitude, h.longitude, lat, lon)
            away.text = if (d < 1000) "%.0f m".format(d) else "%.2f km".format(d / 1000)
            arrow.angle = (Geo.bearing(h.latitude, h.longitude, lat, lon) - head - declination(h)).toFloat()
            lines.append("\nGPS doğruluğu: ±%.0f m".format(h.accuracy + p.getFloat("dogruluk", 0f)))
        } else {
            away.text = "—"; arrow.angle = null
            lines.append(if (lat == null) "\nBu kayıtta konum yok." else "\nGPS bekleniyor…")
        }
        info.text = lines
    }

    override fun onResume() {
        super.onResume()
        sense.start(Sensor.TYPE_PRESSURE)
        sense.start(Sensor.TYPE_ROTATION_VECTOR)
        autoNeed(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION) { gps.start(1000) }
        show()
    }

    override fun onPause() { sense.stop(); gps.stop(); super.onPause() }
}
