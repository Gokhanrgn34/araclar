package com.gokhan.araclar

import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout

class MainActivity : Screen() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title("Araçlar")
        group("Ölçüm ve mühendislik")
        item("Odak Mesafe Ölçer ve Yön Bulucu", "Kamera odağından uzaklık, pusula", FocusActivity::class.java)
        item("Barometre: Kat ve Rakım", "Yükseklik, dikey hız, basınç düşüşü", AltimeterActivity::class.java)
        item("Titreşim Analizörü", "Frekans grafiği, devir, su terazisi", VibrationActivity::class.java)
        item("Metal ve Kablo Dedektörü", "Manyetik alan (µT), sesli uyarı", MetalActivity::class.java)
        group("Araç ve yolculuk")
        item("Sürüş Telemetrisi", "G kuvveti, 0-100, fren mesafesi, rota", TelemetryActivity::class.java)
        item("Park Yeri Bulucu", "Araçtan inince konumu kaydeder", ParkingActivity::class.java)
        group("Kamera")
        item("Gece Görüş", "Karanlıkta görüntü güçlendirme", NightActivity::class.java)
        item("Metin ve Plaka Okuyucu", "OCR, kopyala, çevir", OcrActivity::class.java)
        group("Ses ve bağlantı")
        item("Ultrasonik Mesafe ve Akustik", "Duvar mesafesi, yankı süresi", AcousticActivity::class.java)
        item("Çevrimdışı Telsiz", "Bluetooth veya Wi-Fi ile bas-konuş", WalkieActivity::class.java)
        note("Ölçümler telefon sensörleriyle yapılır ve yaklaşıktır; ölçü aleti yerine geçmez.")
    }

    private fun group(s: String) {
        text(s, 14f, WARN).setPadding(0, dp(16), 0, dp(2))
    }

    private fun item(name: String, desc: String, target: Class<*>) {
        val t = text("$name\n$desc", 16f)
        t.background = card(this)
        t.setPadding(dp(16), dp(12), dp(16), dp(12))
        t.layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) }
        t.setOnClickListener { startActivity(Intent(this, target)) }
    }
}
