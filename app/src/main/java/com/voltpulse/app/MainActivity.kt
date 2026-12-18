package com.voltpulse.app

import android.app.Activity
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.Locale

class MainActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var content: LinearLayout
    private var fahrenheit = false
    private var selectedTab = "Dashboard"

    private val refresh = object : Runnable {
        override fun run() {
            if (!isFinishing) {
                render()
                handler.postDelayed(this, 2_000L)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = 0xFF05070A.toInt()
        window.navigationBarColor = 0xFF05070A.toInt()
        buildShell()
        render()
    }

    override fun onResume() {
        super.onResume()
        handler.removeCallbacks(refresh)
        handler.post(refresh)
    }

    override fun onPause() {
        handler.removeCallbacks(refresh)
        super.onPause()
    }

    private fun buildShell() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF05070A.toInt())
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(16))
            setBackgroundColor(0xFF0B0E14.toInt())
        }
        val brand = TextView(this).apply {
            text = "VoltPulse"
            textSize = 22f
            setTextColor(0xFFFFFFFF.toInt())
            typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
        }
        val subtitle = TextView(this).apply {
            text = "BATTERY DIAGNOSTICS"
            textSize = 9f
            letterSpacing = 0.16f
            setTextColor(0xFF94A3B8.toInt())
        }
        val brandColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(brand)
            addView(subtitle)
        }
        header.addView(brandColumn, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(TextView(this).apply {
            text = "● LIVE"
            textSize = 11f
            setTextColor(0xFF34D399.toInt())
        })
        root.addView(header)

        val tabs = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        listOf("Dashboard", "Health", "Device").forEach { tab ->
            val button = TextView(this).apply {
                text = tab
                textSize = 12f
                gravity = Gravity.CENTER
                setPadding(dp(12), dp(10), dp(12), dp(10))
                setTextColor(if (selectedTab == tab) 0xFF34D399.toInt() else 0xFF94A3B8.toInt())
                setOnClickListener {
                    selectedTab = tab
                    render()
                }
            }
            tabs.addView(button, LinearLayout.LayoutParams(0, -2, 1f))
        }
        root.addView(tabs)

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            setPadding(dp(14), dp(8), dp(14), dp(24))
        }
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    private fun render() {
        if (!::content.isInitialized) return
        val snapshot = BatterySnapshot.read(this)
        content.removeAllViews()
        when (selectedTab) {
            "Dashboard" -> renderDashboard(snapshot)
            "Health" -> renderHealth(snapshot)
            else -> renderDevice(snapshot)
        }
    }

    private fun renderDashboard(s: BatterySnapshot) {
        val hero = card().apply {
            gravity = Gravity.CENTER
            setPadding(dp(18), dp(22), dp(18), dp(20))
        }
        hero.addView(BatteryGauge(this).apply { percent = s.level }, LinearLayout.LayoutParams(dp(190), dp(190)))
        hero.addView(label(s.level?.let { "$it% battery" } ?: "Battery level unavailable", 21f, 0xFFFFFFFF.toInt(), true))
        hero.addView(label(s.status, 13f, 0xFF34D399.toInt()))
        hero.addView(label("${s.source} • live device reading", 11f, 0xFF94A3B8.toInt()))
        content.addView(hero, marginBottom())

        val grid = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }
        val right = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }
        left.addView(metric("Current", s.currentMa?.let { String.format(Locale.US, "%.0f mA", it) } ?: "Unavailable", "Raw battery-current sensor"))
        left.addView(metric("Temperature", s.temperatureC?.let {
            val shown = if (fahrenheit) it * 9.0 / 5.0 + 32.0 else it
            String.format(Locale.US, "%.1f °%s", shown, if (fahrenheit) "F" else "C")
        } ?: "Unavailable", "Tap to switch °C / °F").apply {
            setOnClickListener { fahrenheit = !fahrenheit; render() }
        })
        right.addView(metric("Voltage", s.voltageMv?.let { String.format(Locale.US, "%.3f V", it / 1000.0) } ?: "Unavailable", "Battery voltage"))
        right.addView(metric("Power", s.powerW?.let { String.format(Locale.US, "%.2f W", it) } ?: "Unavailable", "Calculated from current × voltage"))
        grid.addView(left)
        grid.addView(right)
        content.addView(grid, marginBottom())
        content.addView(metric("Battery technology", s.technology ?: "Unavailable", "Reported by device firmware"), marginBottom())
        content.addView(metric("Battery health state", s.health, "Android-reported health flag"), marginBottom())
    }

    private fun renderHealth(s: BatterySnapshot) {
        content.addView(sectionTitle("Battery health & capacity"))
        content.addView(metric("Android health flag", s.health, "Not a battery-health percentage"), marginBottom())
        content.addView(metric("Charge counter", s.chargeCounterUah?.let { String.format(Locale.US, "%.0f mAh", it / 1000.0) } ?: "Unavailable", "Counter reading; not guaranteed full capacity"), marginBottom())
        content.addView(metric("Design capacity", "Unavailable", "Not consistently exposed by public Android APIs"), marginBottom())
        content.addView(metric("Full-charge capacity", "Unavailable", "Requires supported device-specific telemetry"), marginBottom())
        content.addView(metric("Cycle count", "Unavailable", "Not consistently exposed across Android devices"), marginBottom())
        content.addView(label("VoltPulse will not invent a health score from incomplete readings.", 12f, 0xFF94A3B8.toInt()))
    }

    private fun renderDevice(s: BatterySnapshot) {
        content.addView(sectionTitle("Device & power source"))
        content.addView(metric("Manufacturer", android.os.Build.MANUFACTURER, "Android device information"), marginBottom())
        content.addView(metric("Model", android.os.Build.MODEL, "Device model"), marginBottom())
        content.addView(metric("Android version", android.os.Build.VERSION.RELEASE, "API ${android.os.Build.VERSION.SDK_INT}"), marginBottom())
        content.addView(metric("Power source", s.source, "Detected from battery status broadcast"), marginBottom())
        content.addView(metric("Charging status", s.status, "Detected from battery status broadcast"), marginBottom())
        content.addView(metric("Technology", s.technology ?: "Unavailable", "Reported by device firmware"), marginBottom())
    }

    private fun metric(title: String, value: String, hint: String): LinearLayout {
        val box = card().apply { setPadding(dp(14), dp(13), dp(14), dp(13)) }
        box.addView(label(title, 11f, 0xFF94A3B8.toInt()))
        box.addView(label(value, 18f, 0xFFFFFFFF.toInt(), true))
        box.addView(label(hint, 9f, 0xFF64748B.toInt()))
        return box
    }

    private fun sectionTitle(text: String) = label(text, 18f, 0xFFFFFFFF.toInt(), true).apply {
        setPadding(dp(2), dp(12), dp(2), dp(12))
    }

    private fun card() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(12), dp(12), dp(12), dp(12))
        background = android.graphics.drawable.GradientDrawable().apply {
            setColor(0xFF141923.toInt())
            cornerRadius = dp(20).toFloat()
            setStroke(dp(1), 0xFF273244.toInt())
        }
    }

    private fun label(text: String, size: Float, color: Int, bold: Boolean = false) =
        TextView(this).apply {
            this.text = text
            textSize = size
            setTextColor(color)
            if (bold) typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
            setPadding(0, dp(3), 0, dp(3))
        }

    private fun marginBottom() = LinearLayout.LayoutParams(-1, -2).apply {
        bottomMargin = dp(10)
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}

private class BatteryGauge(context: android.content.Context) : View(context) {
    var percent: Int? = null
        set(value) { field = value?.coerceIn(0, 100); invalidate() }

    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF263244.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 12f
        strokeCap = Paint.Cap.ROUND
    }
    private val progress = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF10B981.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 12f
        strokeCap = Paint.Cap.ROUND
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        textSize = 43f
        textAlign = Paint.Align.CENTER
        typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val inset = 16f
        val rect = RectF(inset, inset, width - inset, height - inset)
        canvas.drawArc(rect, -90f, 360f, false, track)
        percent?.let { canvas.drawArc(rect, -90f, 360f * it / 100f, false, progress) }
        canvas.drawText(percent?.let { "$it%" } ?: "--", width / 2f, height / 2f + 15f, text)
    }
}
