package com.gokhan.araclar

import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.*
import android.widget.*

const val BG = 0xFF101418.toInt()
const val CARD = 0xFF1C232B.toInt()
const val ACCENT = 0xFF4FD1C5.toInt()
const val WARN = 0xFFF6AD55.toInt()
const val FG = 0xFFE2E8F0.toInt()
const val DIM = 0xFF94A3B8.toInt()

fun Context.dp(v: Int) = (v * resources.displayMetrics.density).toInt()

/** Bütün araç ekranlarının ortak iskeleti. */
abstract class Screen : Activity() {
    lateinit var root: LinearLayout
    private var pending: (() -> Unit)? = null
    private var refused = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(24))
        }
        val scroll = ScrollView(this).apply {
            setBackgroundColor(BG)
            addView(root)
            setOnApplyWindowInsetsListener { v, insets ->
                val b = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
                v.setPadding(b.left, b.top, b.right, b.bottom)
                insets
            }
        }
        setContentView(scroll)
    }

    fun text(s: String = "", size: Float = 15f, color: Int = FG): TextView {
        val t = TextView(this)
        t.text = s; t.textSize = size; t.setTextColor(color)
        t.setPadding(0, dp(4), 0, dp(4))
        root.addView(t)
        return t
    }

    fun title(s: String) = text(s, 22f, ACCENT)
    fun big(s: String = "—") = text(s, 52f).apply { gravity = Gravity.CENTER; typeface = Typeface.MONOSPACE }
    fun note(s: String) = text(s, 13f, DIM)

    fun button(s: String, parent: ViewGroup = root, onClick: () -> Unit): Button {
        val b = Button(this)
        b.text = s; b.isAllCaps = false
        b.setOnClickListener { onClick() }
        parent.addView(b, LinearLayout.LayoutParams(if (parent === root) -1 else 0, -2, 1f).apply {
            if (parent === root) weight = 0f
        })
        return b
    }

    fun row(): LinearLayout = LinearLayout(this).also { root.addView(it, -1, -2) }

    fun <T : View> add(v: T, heightDp: Int): T {
        root.addView(v, LinearLayout.LayoutParams(-1, dp(heightDp)).apply { topMargin = dp(8) })
        return v
    }

    fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    fun granted(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    /** İzinler varsa hemen, yoksa verilince çalıştırır. */
    fun need(vararg perms: String, then: () -> Unit) {
        val missing = perms.filter { !granted(it) }
        if (missing.isEmpty()) then() else {
            pending = then
            requestPermissions(missing.toTypedArray(), 1)
        }
    }

    /** onResume için: reddedildiyse tekrar sorup döngüye girmez. */
    fun autoNeed(vararg perms: String, then: () -> Unit) {
        if (!refused || perms.all { granted(it) }) need(*perms, then = then)
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        if (results.isNotEmpty() && results.all { it == PackageManager.PERMISSION_GRANTED }) pending?.invoke()
        else if (results.isNotEmpty()) {
            refused = true
            toast("Bu araç için izin gerekli. Ayarlar → Uygulamalar → Araçlar → İzinler.")
        }
        pending = null
    }
}

/** Basit çizgi grafik. */
class Graph(c: Context, private val label: String = "") : View(c) {
    private var data = FloatArray(0)
    private var top = 1f
    private var bottom = 0f
    private val rolling = ArrayDeque<Float>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    fun push(v: Float, keep: Int = 200) {
        rolling.addLast(v)
        while (rolling.size > keep) rolling.removeFirst()
        set(rolling.toFloatArray())
    }

    fun set(values: FloatArray) {
        data = values
        top = values.maxOrNull() ?: 1f
        bottom = minOf(0f, values.minOrNull() ?: 0f)
        if (top - bottom < 0.001f) top = bottom + 0.001f
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(CARD)
        paint.style = Paint.Style.FILL
        paint.color = DIM; paint.textSize = context.dp(12).toFloat()
        canvas.drawText("$label  en çok %.2f".format(top), context.dp(8).toFloat(), context.dp(16).toFloat(), paint)
        if (data.size < 2) return
        val path = Path()
        for (i in data.indices) {
            val x = i * width / (data.size - 1f)
            val y = height - 4 - (data[i] - bottom) / (top - bottom) * (height - context.dp(26))
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        paint.style = Paint.Style.STROKE; paint.strokeWidth = context.dp(2).toFloat(); paint.color = ACCENT
        canvas.drawPath(path, paint)
    }
}

/** Hedefi gösteren ok; açı telefonun baktığı yöne göredir. */
class Arrow(c: Context) : View(c) {
    var angle: Float? = null
        set(v) { field = v; invalidate() }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f; val cy = height / 2f
        val r = minOf(cx, cy) - 4
        paint.style = Paint.Style.FILL; paint.color = CARD
        canvas.drawCircle(cx, cy, r, paint)
        val a = angle ?: return
        canvas.rotate(a, cx, cy)
        val p = Path().apply {
            moveTo(cx, cy - r * 0.85f); lineTo(cx + r * 0.4f, cy + r * 0.6f)
            lineTo(cx, cy + r * 0.3f); lineTo(cx - r * 0.4f, cy + r * 0.6f); close()
        }
        paint.color = WARN
        canvas.drawPath(p, paint)
    }
}

fun card(c: Context) = GradientDrawable().apply { setColor(CARD); cornerRadius = c.dp(14).toFloat() }
