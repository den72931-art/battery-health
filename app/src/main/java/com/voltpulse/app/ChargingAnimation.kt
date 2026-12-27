package com.voltpulse.app

import android.animation.ValueAnimator
import android.app.Activity
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.app.ActivityOptions
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

object ChargingAnimationPreferences {
    const val PREFS_NAME = "volt_pulse_settings"
    const val KEY_ENABLED = "charging_animation_enabled"
    const val KEY_OVERLAY_ENABLED = "charging_overlay_enabled"
    const val KEY_KEEP_WATCHER_ALIVE = "keep_charging_watcher_alive"
    const val KEY_STYLE = "charging_animation_style"
    const val KEY_PERMISSION_PENDING = "charging_permission_pending"
    const val KEY_LAST_EVENT_TIME = "charging_last_event_time"
    const val KEY_LAST_EVENT_SUMMARY = "charging_last_event_summary"
    const val KEY_HEARTBEAT_TIME = "service_last_heartbeat_time"
    const val KEY_HEARTBEAT_SOURCE = "service_last_heartbeat_source"
    const val KEY_LAST_DISMISSED_AT = "charging_last_dismissed_at"

    fun isEnabled(prefs: SharedPreferences): Boolean = prefs.getBoolean(KEY_ENABLED, false)
    fun isOverlayEnabled(prefs: SharedPreferences): Boolean = prefs.getBoolean(KEY_OVERLAY_ENABLED, false)
    fun isKeepWatcherAlive(prefs: SharedPreferences): Boolean = prefs.getBoolean(KEY_KEEP_WATCHER_ALIVE, false)

    fun recordEvent(context: Context, summary: String) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putLong(KEY_LAST_EVENT_TIME, System.currentTimeMillis())
            .putString(KEY_LAST_EVENT_SUMMARY, summary)
            .apply()
    }

    fun lastEventSummary(prefs: SharedPreferences): Pair<Long, String?> =
        prefs.getLong(KEY_LAST_EVENT_TIME, 0L) to prefs.getString(KEY_LAST_EVENT_SUMMARY, null)

    fun recordHeartbeat(context: Context, source: String) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putLong(KEY_HEARTBEAT_TIME, System.currentTimeMillis())
            .putString(KEY_HEARTBEAT_SOURCE, source)
            .apply()
    }

    fun lastHeartbeat(prefs: SharedPreferences): Pair<Long, String?> =
        prefs.getLong(KEY_HEARTBEAT_TIME, 0L) to prefs.getString(KEY_HEARTBEAT_SOURCE, null)
}

enum class ChargingAnimationStyle(val title: String, val description: String) {
    CLASSIC_GLOW("Classic Glow", "Soft glow around the battery"),
    FUTURISTIC_RING("Futuristic Ring", "Rotating energy ring"),
    BATTERY_FILL("Battery Fill", "Animated battery filling up"),
    BUBBLE_STYLE("Bubble Style", "Floating charging bubbles"),
    LIQUID_FLOW("Liquid Flow", "Flowing liquid charge"),
    ENERGY_RING("Energy Ring", "Orbiting energy particles"),
    MINIMAL_CIRCLE("Minimal Circle", "Clean percentage ring"),
    CUTE_MASCOT("Cute Mascot", "A friendly animated charging face");

    companion object {
        fun fromName(name: String?): ChargingAnimationStyle =
            entries.firstOrNull { it.name == name } ?: FUTURISTIC_RING
    }
}

private fun parseBatteryLevel(intent: Intent?): Int? {
    if (intent == null) return null
    val raw = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
    val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
    return if (raw >= 0 && scale > 0) (raw * 100 / scale).coerceIn(0, 100) else null
}

private fun parseChargingStatusLabel(intent: Intent?): String =
    when (intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1)) {
        BatteryManager.BATTERY_STATUS_FULL -> "Battery full"
        BatteryManager.BATTERY_STATUS_CHARGING -> "Charging in progress"
        BatteryManager.BATTERY_STATUS_DISCHARGING -> "Discharging"
        BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "Power connected • not charging"
        else -> "Power connected"
    }

class ChargingAnimationActivity : Activity() {
    private val uiHandler = Handler(Looper.getMainLooper())
    private val clearKeepScreenOn = Runnable {
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
    private lateinit var animationView: ChargingAnimationView
    private lateinit var headerLabel: TextView
    private lateinit var levelLabel: TextView
    private lateinit var statusLabel: TextView
    private lateinit var detailLabel: TextView
    private lateinit var hintLabel: TextView
    private var previewMode = false
    private var receiverRegistered = false
    private var closedByUnplug = false

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_BATTERY_CHANGED -> updateBattery(intent)
                Intent.ACTION_POWER_DISCONNECTED -> if (!previewMode) {
                    closedByUnplug = true
                    finish()
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = 0xFF05070A.toInt()
        window.navigationBarColor = 0xFF05070A.toInt()
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        if (Build.VERSION.SDK_INT >= 28) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        renderFromIntent(intent)
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }
        registerReceiver(batteryReceiver, filter)
        receiverRegistered = true
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (::animationView.isInitialized) animationView.stop()
        renderFromIntent(intent)
    }

    private fun renderFromIntent(launchIntent: Intent) {
        val prefs = getSharedPreferences(ChargingAnimationPreferences.PREFS_NAME, MODE_PRIVATE)
        val style = launchIntent.getStringExtra("preview_style")?.let { ChargingAnimationStyle.fromName(it) }
            ?: ChargingAnimationStyle.fromName(prefs.getString(ChargingAnimationPreferences.KEY_STYLE, null))
        previewMode = launchIntent.getBooleanExtra("preview_mode", false)

        // Keep screen bright briefly so the animation is visible, then allow sleep to avoid burn-in.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        uiHandler.removeCallbacks(clearKeepScreenOn)
        uiHandler.postDelayed(clearKeepScreenOn, KEEP_SCREEN_ON_TIMEOUT_MS)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(24, 32, 24, 28)
            setBackgroundColor(0xFF05070A.toInt())
            isClickable = true
            setOnClickListener { finish() }
        }
        headerLabel = TextView(this).apply {
            text = if (previewMode) "VOLTPULSE • ANIMATION PREVIEW" else "VOLTPULSE • CHARGING"
            textSize = 12f
            letterSpacing = 0.18f
            setTextColor(0xFF94A3B8.toInt())
            gravity = Gravity.CENTER
        }
        root.addView(headerLabel)
        animationView = ChargingAnimationView(this, style)
        root.addView(animationView, LinearLayout.LayoutParams(-1, 0, 1f))
        levelLabel = TextView(this).apply {
            text = "--%"
            textSize = 34f
            setTextColor(0xFFFFFFFF.toInt())
            gravity = Gravity.CENTER
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        statusLabel = TextView(this).apply {
            text = if (previewMode) "Live preview • real battery level" else "Power connected"
            textSize = 14f
            setTextColor(0xFF34D399.toInt())
            gravity = Gravity.CENTER
        }
        detailLabel = TextView(this).apply {
            text = ""
            textSize = 12f
            setTextColor(0xFF94A3B8.toInt())
            gravity = Gravity.CENTER
            setPadding(0, 8, 0, 0)
        }
        root.addView(levelLabel)
        root.addView(statusLabel)
        root.addView(detailLabel)
        root.addView(Button(this).apply {
            text = "Close"
            isAllCaps = false
            setTextColor(0xFFE2E8F0.toInt())
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(0xFF1E293B.toInt())
                cornerRadius = 24f
                setStroke(1, 0xFF334155.toInt())
            }
            setPadding(48, 16, 48, 16)
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = 20 })
        hintLabel = TextView(this).apply {
            text = "${style.title}  •  Tap anywhere or press Back to close"
            textSize = 11f
            setTextColor(0xFF64748B.toInt())
            gravity = Gravity.CENTER
            setPadding(0, 14, 0, 0)
        }
        root.addView(hintLabel)
        setContentView(root)
        applyImmersiveMode()

        // Immediately populate from sticky battery broadcast so there is no "--%" flash.
        val sticky = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        if (sticky != null) updateBattery(sticky)

        if (!previewMode) {
            (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                .cancel(ChargingAnimationReceiver.NOTIFICATION_ID)
            ChargingAnimationPreferences.recordEvent(this, "Activity displayed (${style.title})")
        }
    }

    private fun applyImmersiveMode() {
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.let { controller ->
                controller.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                controller.systemBarsBehavior =
                    WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                )
        }
    }

    private fun updateBattery(intent: Intent) {
        val level = parseBatteryLevel(intent)
        levelLabel.text = level?.let { "$it%" } ?: "--%"
        statusLabel.text = if (previewMode) "Preview • ${parseChargingStatusLabel(intent)}" else parseChargingStatusLabel(intent)
        animationView.level = level ?: 0

        val snapshot = BatterySnapshot.read(this)
        val details = buildList {
            snapshot.voltageMv?.let { add("%.2f V".format(it / 1000.0)) }
            snapshot.currentMa?.let { add("%.0f mA".format(it)) }
            snapshot.powerW?.let { add("%.1f W".format(it)) }
            snapshot.temperatureC?.let { add("%.1f °C".format(it)) }
        }
        detailLabel.text = details.joinToString("  •  ")
    }

    override fun onDestroy() {
        val shouldStandby = isFinishing && !previewMode && !closedByUnplug
        uiHandler.removeCallbacks(clearKeepScreenOn)
        if (receiverRegistered) {
            runCatching { unregisterReceiver(batteryReceiver) }
            receiverRegistered = false
        }
        if (::animationView.isInitialized) animationView.stop()
        if (shouldStandby) {
            ChargingAnimationDispatcher.onDismissedForNow(applicationContext)
        }
        super.onDestroy()
    }

    companion object {
        private const val KEEP_SCREEN_ON_TIMEOUT_MS = 30_000L
    }
}

class ChargingAnimationView(context: Context, private val style: ChargingAnimationStyle) : View(context) {
    var level: Int = 50
        set(value) {
            field = value.coerceIn(0, 100)
            invalidate()
        }

    var animate: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            if (value && isAttachedToWindow && windowVisibility == VISIBLE) {
                if (!animator.isStarted) animator.start()
            } else {
                animator.cancel()
                phase = STATIC_PHASE
                invalidate()
            }
        }

    private var phase = STATIC_PHASE
    private val animator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 2400L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            phase = it.animatedValue as Float
            invalidate()
        }
    }

    // Reusable drawing objects to avoid per-frame allocations in onDraw().
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.style = Paint.Style.FILL
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = android.graphics.Typeface.DEFAULT_BOLD
    }
    private val rect = RectF()
    private val innerRect = RectF()
    private val path = Path()

    private val green = 0xFF34D399.toInt()
    private val cyan = 0xFF38BDF8.toInt()
    private val white = 0xFFE2E8F0.toInt()
    private val muted = 0xFF263244.toInt()
    private val mascotYellow = 0xFFFFD166.toInt()
    private val mascotInk = 0xFF172033.toInt()

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (animate && windowVisibility == VISIBLE && !animator.isStarted) {
            animator.start()
        }
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE && animate && isAttachedToWindow) {
            if (!animator.isStarted) animator.start()
        } else {
            animator.cancel()
        }
    }

    override fun onDetachedFromWindow() {
        animator.cancel()
        super.onDetachedFromWindow()
    }

    fun stop() {
        animator.cancel()
    }

    private fun useStroke(color: Int, width: Float): Paint {
        strokePaint.color = color
        strokePaint.alpha = (color ushr 24) and 0xFF
        strokePaint.strokeWidth = width
        return strokePaint
    }

    private fun useFill(color: Int, alpha: Int = (color ushr 24) and 0xFF): Paint {
        fillPaint.color = color
        fillPaint.alpha = alpha.coerceIn(0, 255)
        return fillPaint
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val radius = (width.coerceAtMost(height) * 0.27f).coerceAtLeast(36f)
        when (style) {
            ChargingAnimationStyle.CLASSIC_GLOW -> drawClassic(canvas, cx, cy, radius)
            ChargingAnimationStyle.FUTURISTIC_RING -> drawFuturistic(canvas, cx, cy, radius)
            ChargingAnimationStyle.BATTERY_FILL -> drawBattery(canvas, cx, cy, radius)
            ChargingAnimationStyle.BUBBLE_STYLE -> drawBubbles(canvas, cx, cy, radius)
            ChargingAnimationStyle.LIQUID_FLOW -> drawLiquid(canvas, cx, cy, radius)
            ChargingAnimationStyle.ENERGY_RING -> drawEnergy(canvas, cx, cy, radius)
            ChargingAnimationStyle.MINIMAL_CIRCLE -> drawMinimal(canvas, cx, cy, radius)
            ChargingAnimationStyle.CUTE_MASCOT -> drawMascot(canvas, cx, cy, radius)
        }
    }

    private fun drawClassic(c: Canvas, x: Float, y: Float, r: Float) {
        val pulse = 0.5 + 0.5 * sin(phase * 2 * PI)
        val glowAlpha = (35 + 35 * pulse).toInt().coerceIn(20, 90)
        c.drawCircle(x, y, r * (1.35f + 0.08f * sin(phase * 2 * PI).toFloat()), useFill(green, glowAlpha))
        rect.set(x - r * .62f, y - r * .42f, x + r * .62f, y + r * .42f)
        c.drawRoundRect(rect, r * .12f, r * .12f, useStroke(white, 6f))
        innerRect.set(x - r * .52f, y - r * .32f, x - r * .52f + r * 1.04f * level / 100f, y + r * .32f)
        c.drawRoundRect(innerRect, r * .08f, r * .08f, useFill(green))
        drawBolt(c, x, y, r * .34f)
    }

    private fun drawFuturistic(c: Canvas, x: Float, y: Float, r: Float) {
        c.drawCircle(x, y, r, useStroke(muted, 12f))
        rect.set(x - r, y - r, x + r, y + r)
        c.drawArc(rect, -90f + 360f * phase, 270f, false, useStroke(cyan, 10f))
        innerRect.set(x - r * .78f, y - r * .78f, x + r * .78f, y + r * .78f)
        c.drawArc(innerRect, 90f - 360f * phase, level * 3.6f, false, useStroke(green, 7f))
        drawBolt(c, x, y, r * .32f)
    }

    private fun drawBattery(c: Canvas, x: Float, y: Float, r: Float) {
        rect.set(x - r * .62f, y - r * .42f, x + r * .62f, y + r * .42f)
        c.drawRoundRect(rect, r * .12f, r * .12f, useStroke(white, 7f))
        innerRect.set(x - r * .18f, y - r * .5f, x + r * .18f, y - r * .42f)
        c.drawRoundRect(innerRect, 5f, 5f, useFill(white))
        val fillWidth = (rect.width() - 16f).coerceAtLeast(0f) * level / 100f
        innerRect.set(rect.left + 8f, rect.top + 8f, rect.left + 8f + fillWidth, rect.bottom - 8f)
        c.drawRoundRect(innerRect, 8f, 8f, useFill(green))
        drawBolt(c, x, y, r * .28f)
    }

    private fun drawBubbles(c: Canvas, x: Float, y: Float, r: Float) {
        for (i in 0 until 12) {
            val a = i * 0.71f
            val yy = y + r * 1.25f - ((phase * 1.8f + i * .13f) % 1f) * r * 2.5f
            val xx = x + sin(a + phase * 2 * PI).toFloat() * r * .85f
            val size = r * (.045f + (i % 3) * .018f)
            c.drawCircle(xx, yy, size, useFill(if (i % 2 == 0) green else cyan, 150))
        }
        c.drawCircle(x, y, r * .62f, useStroke(white, 5f))
        c.drawCircle(x, y, r * .48f, useStroke(green, 8f))
        drawBolt(c, x, y, r * .3f)
    }

    private fun drawLiquid(c: Canvas, x: Float, y: Float, r: Float) {
        rect.set(x - r * .62f, y - r * .75f, x + r * .62f, y + r * .75f)
        c.drawRoundRect(rect, r * .18f, r * .18f, useStroke(white, 6f))
        val top = rect.bottom - (rect.height() - 12f).coerceAtLeast(0f) * level / 100f
        path.reset()
        path.moveTo(rect.left + 7f, top)
        val waveAmp = (r * 0.08f).coerceAtMost(8f)
        for (i in 0..24) {
            val px = rect.left + 7f + (rect.width() - 14f) * i / 24f
            val py = (top + sin(i * .45 + phase * 2 * PI).toFloat() * waveAmp)
                .coerceIn(rect.top + 6f, rect.bottom - 7f)
            path.lineTo(px, py)
        }
        path.lineTo(rect.right - 7f, rect.bottom - 7f)
        path.lineTo(rect.left + 7f, rect.bottom - 7f)
        path.close()
        c.drawPath(path, useFill(green))
        drawBolt(c, x, y, r * .28f)
    }

    private fun drawEnergy(c: Canvas, x: Float, y: Float, r: Float) {
        c.drawCircle(x, y, r, useStroke(muted, 5f))
        rect.set(x - r, y - r, x + r, y + r)
        c.drawArc(rect, -90f, level * 3.6f, false, useStroke(green, 8f))
        for (i in 0 until 18) {
            val a = (i / 18f + phase) * 2 * PI
            val px = x + cos(a).toFloat() * r
            val py = y + sin(a).toFloat() * r
            c.drawCircle(px, py, if (i % 3 == 0) 6f else 3.5f, useFill(if (i % 2 == 0) cyan else green))
        }
        drawBolt(c, x, y, r * .28f)
    }

    private fun drawMinimal(c: Canvas, x: Float, y: Float, r: Float) {
        c.drawCircle(x, y, r * .86f, useStroke(muted, 8f))
        rect.set(x - r * .86f, y - r * .86f, x + r * .86f, y + r * .86f)
        c.drawArc(rect, -90f, level * 3.6f, false, useStroke(green, 8f))
        textPaint.color = white
        textPaint.textSize = r * .42f
        c.drawText("$level%", x, y + r * .14f, textPaint)
    }

    private fun drawMascot(c: Canvas, x: Float, y: Float, r: Float) {
        val bob = sin(phase * 2 * PI).toFloat() * r * .06f
        c.drawCircle(x, y + bob, r * .68f, useFill(mascotYellow))
        c.drawCircle(x - r * .22f, y - r * .10f + bob, r * .07f, useFill(mascotInk))
        c.drawCircle(x + r * .22f, y - r * .10f + bob, r * .07f, useFill(mascotInk))
        rect.set(x - r * .22f, y + bob, x + r * .22f, y + r * .32f + bob)
        c.drawArc(rect, 10f, 160f, false, useStroke(mascotInk, 5f))
        rect.set(x - r * .58f, y + r * .72f, x + r * .58f, y + r * .82f)
        c.drawRoundRect(rect, 12f, 12f, useFill(muted))
        innerRect.set(x - r * .58f, y + r * .72f, x - r * .58f + r * 1.16f * level / 100f, y + r * .82f)
        c.drawRoundRect(innerRect, 12f, 12f, useFill(green))
        c.drawCircle(x + r * .78f, y - r * .55f, 8f, useFill(cyan, (100 + 155 * phase).toInt()))
    }

    private fun drawBolt(c: Canvas, x: Float, y: Float, r: Float) {
        path.reset()
        path.moveTo(x + r * .12f, y - r)
        path.lineTo(x - r * .42f, y + r * .05f)
        path.lineTo(x - r * .05f, y + r * .05f)
        path.lineTo(x - r * .16f, y + r)
        path.lineTo(x + r * .42f, y - r * .12f)
        path.lineTo(x + r * .08f, y - r * .12f)
        path.close()
        c.drawPath(path, useFill(0xFFFFFFFF.toInt()))
    }

    companion object {
        private const val STATIC_PHASE = 0.25f
    }
}

object ChargingAnimationDispatcher {
    private const val DEDUP_WINDOW_MS = 2_000L
    private const val DISCONNECT_DEBOUNCE_MS = 700L
    const val DISMISS_TTL_MS = 5L * 60_000L
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
    @Volatile
    private var lastConnectElapsedMs = 0L
    @Volatile
    private var lastPluggedState: Boolean? = null
    @Volatile
    private var dismissedForCurrentWake = false
    private var pendingDisconnect: Runnable? = null
    private var pendingDisconnectComplete: (() -> Unit)? = null

    fun shouldDispatchConnect(nowElapsedMs: Long, previousElapsedMs: Long): Boolean =
        previousElapsedMs == 0L || nowElapsedMs - previousElapsedMs >= DEDUP_WINDOW_MS

    fun shouldShowOnScreenWake(
        isCharging: Boolean,
        isLocked: Boolean,
        enabled: Boolean,
        dismissedForWake: Boolean
    ): Boolean = isCharging && isLocked && enabled && !dismissedForWake

    fun isDismissedForWakeExpired(
        nowMs: Long,
        dismissedAtMs: Long,
        ttlMs: Long = DISMISS_TTL_MS
    ): Boolean = dismissedAtMs <= 0L || nowMs - dismissedAtMs >= ttlMs

    fun shouldStayInStandby(
        enabled: Boolean,
        isPlugged: Boolean,
        keepWatcherAlive: Boolean
    ): Boolean = enabled && (isPlugged || keepWatcherAlive)

    fun detectPlugTransition(previousPlugged: Boolean?, currentPlugged: Boolean): String? = when {
        previousPlugged == false && currentPlugged -> Intent.ACTION_POWER_CONNECTED
        previousPlugged == true && !currentPlugged -> Intent.ACTION_POWER_DISCONNECTED
        else -> null
    }

    fun shouldStartOverlayImmediately(action: String?): Boolean =
        action == ChargingOverlayService.ACTION_SHOW || action == ChargingOverlayService.ACTION_PREVIEW

    fun canUseFullScreenIntent(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 34) return true
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        return runCatching { manager.canUseFullScreenIntent() }.getOrDefault(false)
    }

    fun scheduleServiceRestart(
        context: Context,
        serviceClass: Class<*>,
        action: String?,
        requestCode: Int,
        delayMs: Long = 1_500L
    ): Boolean = runCatching {
        val restartIntent = Intent(context.applicationContext, serviceClass).apply {
            if (action != null) this.action = action
        }
        val pending = PendingIntent.getForegroundService(
            context.applicationContext,
            requestCode,
            restartIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager
        alarm.set(
            android.app.AlarmManager.ELAPSED_REALTIME_WAKEUP,
            SystemClock.elapsedRealtime() + delayMs,
            pending
        )
        true
    }.getOrDefault(false)

    /**
     * Ensures the opted-in background service is running (after app open, reboot, or app update).
     * Never starts a second persistent notification when BatteryMonitorService is already enabled.
     */
    fun ensureWatchersRunning(context: Context, trigger: String = "watchdog") {
        val appContext = context.applicationContext
        val prefs = appContext.getSharedPreferences(ChargingAnimationPreferences.PREFS_NAME, Context.MODE_PRIVATE)
        val bgMonitoring = prefs.getBoolean("background_monitoring", false)
        val animEnabled = ChargingAnimationPreferences.isEnabled(prefs)
        val keepAlive = ChargingAnimationPreferences.isKeepWatcherAlive(prefs)
        val plugged = isCurrentlyPlugged(appContext)

        if (bgMonitoring) {
            runCatching {
                appContext.startForegroundService(Intent(appContext, BatteryMonitorService::class.java))
            }.onFailure { e ->
                ChargingAnimationPreferences.recordEvent(appContext, "Monitor restart failed ($trigger: ${e.javaClass.simpleName})")
            }
            return
        }
        if (shouldStayInStandby(animEnabled, plugged, keepAlive)) {
            runCatching {
                val standby = Intent(appContext, ChargingOverlayService::class.java)
                    .setAction(ChargingOverlayService.ACTION_STANDBY)
                appContext.startForegroundService(standby)
            }.onFailure { e ->
                ChargingAnimationPreferences.recordEvent(appContext, "Standby restart failed ($trigger: ${e.javaClass.simpleName})")
            }
        }
    }

    private fun clearDismissed(prefs: SharedPreferences) {
        dismissedForCurrentWake = false
        if (prefs.getLong(ChargingAnimationPreferences.KEY_LAST_DISMISSED_AT, 0L) != 0L) {
            prefs.edit().putLong(ChargingAnimationPreferences.KEY_LAST_DISMISSED_AT, 0L).apply()
        }
    }

    fun onScreenOff(context: Context? = null) {
        dismissedForCurrentWake = false
        context?.getSharedPreferences(ChargingAnimationPreferences.PREFS_NAME, Context.MODE_PRIVATE)
            ?.let { clearDismissed(it) }
    }

    fun onScreenOn(context: Context, trigger: String = "screen-on") {
        val appContext = context.applicationContext
        val prefs = appContext.getSharedPreferences(ChargingAnimationPreferences.PREFS_NAME, Context.MODE_PRIVATE)
        val dismissedAt = prefs.getLong(ChargingAnimationPreferences.KEY_LAST_DISMISSED_AT, 0L)
        if (dismissedForCurrentWake && isDismissedForWakeExpired(System.currentTimeMillis(), dismissedAt)) {
            clearDismissed(prefs)
        }
        val effectiveDismissed = dismissedForCurrentWake &&
            !isDismissedForWakeExpired(System.currentTimeMillis(), dismissedAt)

        val keyguard = appContext.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        val isLocked = keyguard.isKeyguardLocked
        val isCharging = isCurrentlyPlugged(appContext)
        val enabled = ChargingAnimationPreferences.isEnabled(prefs)
        if (!shouldShowOnScreenWake(isCharging, isLocked, enabled, effectiveDismissed)) return

        lastConnectElapsedMs = 0L
        dispatchConnect(appContext, trigger = trigger, bypassEnabledCheck = false)
    }

    /**
     * Marks the animation dismissed ONLY for the current wake/moment (auto-expiring after
     * DISMISS_TTL_MS even if ACTION_SCREEN_OFF is missed while frozen/killed).
     */
    fun onDismissedForNow(context: Context) {
        val appContext = context.applicationContext
        val prefs = appContext.getSharedPreferences(ChargingAnimationPreferences.PREFS_NAME, Context.MODE_PRIVATE)
        lastConnectElapsedMs = 0L
        dismissedForCurrentWake = true
        prefs.edit().putLong(ChargingAnimationPreferences.KEY_LAST_DISMISSED_AT, System.currentTimeMillis()).apply()

        if (!ChargingAnimationPreferences.isEnabled(prefs) || !isCurrentlyPlugged(appContext)) return

        postFallbackNotification(
            appContext,
            "Dismissed for now — tap to reopen, or lock & wake to show again",
            useFullScreenIntent = false
        )
        runCatching {
            val standby = Intent(appContext, ChargingOverlayService::class.java)
                .setAction(ChargingOverlayService.ACTION_STANDBY)
            appContext.startForegroundService(standby)
        }
        ChargingAnimationPreferences.recordEvent(appContext, "Dismissed for now (will reappear on next lock/wake or replug)")
    }

    fun handleBatteryChanged(context: Context, intent: Intent, trigger: String = "battery-changed") {
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
        val isPlugged = plugged != 0 || status == BatteryManager.BATTERY_STATUS_CHARGING
        val transition = detectPlugTransition(lastPluggedState, isPlugged)
        lastPluggedState = isPlugged
        if (transition != null) {
            handlePowerEvent(context, transition, trigger)
        }
    }

    private fun promotePendingPermission(context: Context, prefs: SharedPreferences) {
        if (prefs.getBoolean(ChargingAnimationPreferences.KEY_PERMISSION_PENDING, false) &&
            Settings.canDrawOverlays(context)
        ) {
            prefs.edit()
                .putBoolean(ChargingAnimationPreferences.KEY_PERMISSION_PENDING, false)
                .putBoolean(ChargingAnimationPreferences.KEY_ENABLED, true)
                .putBoolean(ChargingAnimationPreferences.KEY_OVERLAY_ENABLED, true)
                .apply()
        }
    }

    private fun wakeScreenBriefly(context: Context): Boolean = runCatching {
        val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        if (power.isInteractive) return false
        @Suppress("DEPRECATION")
        val lock = power.newWakeLock(
            PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
            "VoltPulse:ChargingWake"
        )
        lock.setReferenceCounted(false)
        lock.acquire(3500L)
        true
    }.getOrDefault(false)

    fun isCurrentlyPlugged(context: Context): Boolean {
        val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val status = battery?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val plugged = battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        return plugged != 0 || status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
    }

    /**
     * Fires the exact lock-screen / overlay dispatch path without modifying plug state,
     * so users can test lock-screen behavior directly from Settings.
     */
    fun triggerLockScreenTest(context: Context) {
        val appContext = context.applicationContext
        clearDismissed(appContext.getSharedPreferences(ChargingAnimationPreferences.PREFS_NAME, Context.MODE_PRIVATE))
        dispatchConnect(appContext, trigger = "lockscreen-test", bypassEnabledCheck = true)
    }

    fun handlePowerEvent(
        context: Context,
        action: String?,
        trigger: String = "broadcast",
        onComplete: (() -> Unit)? = null
    ) {
        val appContext = context.applicationContext
        val prefs = appContext.getSharedPreferences(ChargingAnimationPreferences.PREFS_NAME, Context.MODE_PRIVATE)
        when (action) {
            Intent.ACTION_POWER_DISCONNECTED -> {
                lastConnectElapsedMs = 0L
                lastPluggedState = false
                clearDismissed(prefs)
                // Debounce brief PD/QC charger renegotiation glitches that emit
                // disconnect -> connect within a few hundred ms right after plug-in.
                pendingDisconnect?.let { mainHandler.removeCallbacks(it) }
                pendingDisconnectComplete?.invoke()
                pendingDisconnectComplete = onComplete
                val stopTask = Runnable {
                    try {
                        pendingDisconnect = null
                        pendingDisconnectComplete = null
                        if (isCurrentlyPlugged(appContext)) {
                            ChargingAnimationPreferences.recordEvent(appContext, "Ignored transient disconnect ($trigger)")
                            return@Runnable
                        }
                        (appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                            .cancel(ChargingAnimationReceiver.NOTIFICATION_ID)
                        val keepAlive = ChargingAnimationPreferences.isKeepWatcherAlive(prefs) &&
                            ChargingAnimationPreferences.isEnabled(prefs) &&
                            !prefs.getBoolean("background_monitoring", false)
                        if (keepAlive) {
                            runCatching {
                                val standby = Intent(appContext, ChargingOverlayService::class.java)
                                    .setAction(ChargingOverlayService.ACTION_STANDBY)
                                appContext.startForegroundService(standby)
                            }
                            ChargingAnimationPreferences.recordEvent(appContext, "Power disconnected — watcher staying in standby ($trigger)")
                        } else {
                            appContext.stopService(Intent(appContext, ChargingOverlayService::class.java))
                            ChargingAnimationPreferences.recordEvent(appContext, "Power disconnected ($trigger)")
                        }
                    } finally {
                        onComplete?.invoke()
                    }
                }
                pendingDisconnect = stopTask
                mainHandler.postDelayed(stopTask, DISCONNECT_DEBOUNCE_MS)
            }
            Intent.ACTION_POWER_CONNECTED -> {
                pendingDisconnect?.let {
                    mainHandler.removeCallbacks(it)
                    pendingDisconnect = null
                }
                pendingDisconnectComplete?.invoke()
                pendingDisconnectComplete = null
                lastPluggedState = true
                clearDismissed(prefs)
                try {
                    dispatchConnect(appContext, trigger = trigger, bypassEnabledCheck = false)
                } finally {
                    onComplete?.invoke()
                }
            }
            else -> onComplete?.invoke()
        }
    }

    private fun dispatchConnect(context: Context, trigger: String, bypassEnabledCheck: Boolean) {
        val prefs = context.getSharedPreferences(ChargingAnimationPreferences.PREFS_NAME, Context.MODE_PRIVATE)
        if (!bypassEnabledCheck) {
            promotePendingPermission(context, prefs)
            if (!ChargingAnimationPreferences.isEnabled(prefs)) {
                ChargingAnimationPreferences.recordEvent(context, "Ignored: charging animation switch is OFF ($trigger)")
                return
            }
            val nowElapsed = SystemClock.elapsedRealtime()
            if (!shouldDispatchConnect(nowElapsed, lastConnectElapsedMs)) return
            lastConnectElapsedMs = nowElapsed
        }
        clearDismissed(prefs)

        val overlayAllowed = Settings.canDrawOverlays(context)
        val overlayPrefEnabled = bypassEnabledCheck || ChargingAnimationPreferences.isOverlayEnabled(prefs)
        val fsiAllowed = canUseFullScreenIntent(context)
        val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val keyguard = context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        val screenLockedOrOff = keyguard.isKeyguardLocked || !power.isInteractive
        val stateLabel = when {
            !power.isInteractive -> "screen-off"
            keyguard.isKeyguardLocked -> "locked"
            else -> "unlocked"
        }

        if (screenLockedOrOff) {
            val woke = wakeScreenBriefly(context)
            // Use official full-screen intent notification when allowed (Android 10-13 automatic,
            // Android 14+ requires user grant via Full-screen notifications toggle).
            val notified = postFallbackNotification(
                context,
                "Power connected ($stateLabel • $trigger) — tap if screen did not open",
                useFullScreenIntent = fsiAllowed
            )
            var activityResult = "skipped-no-overlay"
            if (overlayAllowed && overlayPrefEnabled) {
                activityResult = try {
                    val screen = Intent(context, ChargingAnimationActivity::class.java).addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP
                    )
                    val options = if (Build.VERSION.SDK_INT >= 34) {
                        ActivityOptions.makeBasic().toBundle()
                    } else null
                    context.startActivity(screen, options)
                    "started"
                } catch (e: Exception) {
                    "err:${e.javaClass.simpleName}"
                }
            }
            ChargingAnimationPreferences.recordEvent(
                context,
                "Lock-screen route ($stateLabel • $trigger • fsi=$fsiAllowed • notified=$notified • wake=$woke • activity=$activityResult)"
            )
            return
        }

        if (overlayAllowed && overlayPrefEnabled) {
            try {
                val service = Intent(context, ChargingOverlayService::class.java)
                    .setAction(ChargingOverlayService.ACTION_SHOW)
                context.startForegroundService(service)
                ChargingAnimationPreferences.recordEvent(context, "Started overlay service ($stateLabel • $trigger)")
                return
            } catch (e: Exception) {
                val notified = postFallbackNotification(
                    context,
                    "Overlay blocked (${e.javaClass.simpleName}) — tap to open charging animation",
                    useFullScreenIntent = false
                )
                ChargingAnimationPreferences.recordEvent(
                    context,
                    "Overlay start failed (${e.javaClass.simpleName}) on $stateLabel • fallback notified=$notified"
                )
                return
            }
        }
        val reason = if (!overlayAllowed) "overlay permission not granted" else "overlay toggle OFF"
        val notified = postFallbackNotification(
            context,
            "Tap to open your selected charging animation",
            useFullScreenIntent = false
        )
        ChargingAnimationPreferences.recordEvent(
            context,
            "Notification route ($reason • $stateLabel • $trigger • posted=$notified)"
        )
    }

    fun postFallbackNotification(
        context: Context,
        message: String = "Tap to open your selected charging animation",
        useFullScreenIntent: Boolean = false
    ): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            ChargingAnimationReceiver.CHANNEL_ID,
            "Charging animation",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            enableVibration(false)
            setSound(null, null)
        }
        manager.createNotificationChannel(channel)

        val open = Intent(context, ChargingAnimationActivity::class.java).addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
        )
        val optionsBundle = if (Build.VERSION.SDK_INT >= 34) {
            ActivityOptions.makeBasic()
                .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                .toBundle()
        } else null
        val pending = PendingIntent.getActivity(
            context,
            820,
            open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            optionsBundle
        )
        val builder = Notification.Builder(context, ChargingAnimationReceiver.CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_charging)
            .setContentTitle("VoltPulse charging animation")
            .setContentText(message)
            .setStyle(Notification.BigTextStyle().bigText(message))
            .setContentIntent(pending)
            .setCategory(Notification.CATEGORY_STATUS)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setAutoCancel(true)

        if (useFullScreenIntent && canUseFullScreenIntent(context)) {
            builder.setFullScreenIntent(pending, true)
        }
        manager.notify(ChargingAnimationReceiver.NOTIFICATION_ID, builder.build())
        return true
    }
}

class ChargingAnimationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pendingResult = goAsync()
        try {
            ChargingAnimationDispatcher.handlePowerEvent(
                context,
                intent.action,
                trigger = "manifest",
                onComplete = { runCatching { pendingResult.finish() } }
            )
        } catch (e: Exception) {
            runCatching { pendingResult.finish() }
            throw e
        }
    }

    companion object {
        const val CHANNEL_ID = "volt_pulse_charging_animation_v3"
        const val NOTIFICATION_ID = 82
    }
}

class VoltPulseKeepAliveReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val trigger = if (action == Intent.ACTION_BOOT_COMPLETED) "boot" else "app-update"
        ChargingAnimationPreferences.recordEvent(context, "Keep-alive check ($trigger)")
        ChargingAnimationDispatcher.ensureWatchersRunning(context, trigger = trigger)
    }
}

/**
 * User-authorized TYPE_APPLICATION_OVERLAY charging screen.
 * Always calls startForeground() before any early exit, displays immediately
 * on ACTION_SHOW without failing on stale sticky ACTION_BATTERY_CHANGED reads,
 * verifies power connection after a short grace window, updates live battery
 * readings, keeps screen awake briefly, posts a fallback notification if
 * addView fails, and either stays in sticky standby (when plugged or keep-alive
 * watcher is enabled) or self-closes on power disconnect.
 */
class ChargingOverlayService : Service() {
    private val uiHandler = Handler(Looper.getMainLooper())
    private val clearKeepScreenOn = Runnable {
        val currentOverlay = overlay ?: return@Runnable
        val params = currentOverlay.layoutParams as? WindowManager.LayoutParams ?: return@Runnable
        params.flags = params.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON.inv()
        runCatching { windowManager?.updateViewLayout(currentOverlay, params) }
    }
    private val verifyPowerConnected = Runnable {
        if (!isPreviewActive && !isPowerConnected()) {
            val prefs = getSharedPreferences(ChargingAnimationPreferences.PREFS_NAME, MODE_PRIVATE)
            val keepStandby = !prefs.getBoolean("background_monitoring", false) &&
                ChargingAnimationDispatcher.shouldStayInStandby(
                    enabled = ChargingAnimationPreferences.isEnabled(prefs),
                    isPlugged = false,
                    keepWatcherAlive = ChargingAnimationPreferences.isKeepWatcherAlive(prefs)
                )
            if (keepStandby) {
                ChargingAnimationPreferences.recordEvent(this, "Overlay hidden after grace check — watcher staying in standby")
                enterStandbyMode(isPlugged = false)
            } else {
                ChargingAnimationPreferences.recordEvent(this, "Overlay closed: power not confirmed after grace check")
                stopOverlayAndSelf()
            }
        }
    }
    private var windowManager: WindowManager? = null
    private var overlay: LinearLayout? = null
    private var animation: ChargingAnimationView? = null
    private var levelText: TextView? = null
    private var statusText: TextView? = null
    private var styleTitle: String = ChargingAnimationStyle.FUTURISTIC_RING.title
    private var wakeLock: PowerManager.WakeLock? = null
    private var receiverRegistered = false
    private var isPreviewActive = false
    private var isStandbyActive = false

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val ctx = context ?: this@ChargingOverlayService
            when (intent?.action) {
                Intent.ACTION_BATTERY_CHANGED -> {
                    ChargingAnimationPreferences.recordHeartbeat(ctx, "overlay")
                    ChargingAnimationDispatcher.handleBatteryChanged(ctx, intent, trigger = "overlay-battery-changed")
                    if (!isStandbyActive) updateOverlayBattery(intent)
                }
                Intent.ACTION_POWER_CONNECTED -> {
                    uiHandler.removeCallbacks(verifyPowerConnected)
                    ChargingAnimationDispatcher.handlePowerEvent(ctx, intent.action, trigger = "overlay-service")
                }
                Intent.ACTION_POWER_DISCONNECTED -> {
                    if (!isPreviewActive) {
                        uiHandler.removeCallbacks(verifyPowerConnected)
                        uiHandler.postDelayed(verifyPowerConnected, DISCONNECT_GRACE_MS)
                    }
                }
                Intent.ACTION_SCREEN_OFF -> {
                    ChargingAnimationDispatcher.onScreenOff(ctx)
                    // Hide any active overlay while screen is off so the lock-screen Activity can show cleanly on wake.
                    if (!isPreviewActive && overlay != null) {
                        enterStandbyMode(isPlugged = isPowerConnected())
                    }
                }
                Intent.ACTION_SCREEN_ON -> {
                    if (!isPreviewActive) {
                        ChargingAnimationDispatcher.onScreenOn(ctx, trigger = "overlay-screen-on")
                    }
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        ChargingAnimationPreferences.recordHeartbeat(this, "overlay-create")
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun ensureReceiverRegistered() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(batteryReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(batteryReceiver, filter)
        }
        receiverRegistered = true
    }

    private fun enterStandbyMode(isPlugged: Boolean = isPowerConnected()) {
        isPreviewActive = false
        isStandbyActive = true
        removeOverlayViewOnly()
        ensureReceiverRegistered()
        if (!isPlugged) {
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager)
                .cancel(ChargingAnimationReceiver.NOTIFICATION_ID)
        }
        updateForegroundNotification(standby = true, isPlugged = isPlugged)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        val enteringStandby = action == ACTION_STANDBY || action == null
        val pluggedNow = isPowerConnected()
        // Satisfy startForegroundService() contract unconditionally before any early return.
        startForeground(FOREGROUND_ID, buildForegroundNotification(standby = enteringStandby, isPlugged = pluggedNow))
        ChargingAnimationPreferences.recordHeartbeat(this, if (enteringStandby) "overlay-standby" else "overlay")

        if (action == null) {
            ChargingAnimationPreferences.recordEvent(this, "Overlay service restarted by system (standby)")
        }

        if (action == ACTION_STOP) {
            ChargingAnimationPreferences.recordEvent(this, "Overlay stopped (ACTION_STOP)")
            stopOverlayAndSelf()
            return START_NOT_STICKY
        }

        val prefs = getSharedPreferences(ChargingAnimationPreferences.PREFS_NAME, MODE_PRIVATE)
        val enabled = ChargingAnimationPreferences.isEnabled(prefs)
        val keepAlive = ChargingAnimationPreferences.isKeepWatcherAlive(prefs)
        val shouldKeep = ChargingAnimationDispatcher.shouldStayInStandby(enabled, pluggedNow, keepAlive)

        if (enteringStandby) {
            if (!shouldKeep) {
                stopOverlayAndSelf()
                return START_NOT_STICKY
            }
            enterStandbyMode(isPlugged = pluggedNow)
            return START_STICKY
        }

        val forcePreview = action == ACTION_PREVIEW
        isPreviewActive = forcePreview
        isStandbyActive = false

        if (!ChargingAnimationDispatcher.shouldStartOverlayImmediately(action) && !pluggedNow) {
            ChargingAnimationPreferences.recordEvent(this, "Overlay skipped: unexpected action=$action while unplugged")
            if (shouldKeep && !prefs.getBoolean("background_monitoring", false)) {
                enterStandbyMode(isPlugged = false)
                return START_STICKY
            }
            stopOverlayAndSelf()
            return START_NOT_STICKY
        }
        if (!Settings.canDrawOverlays(this)) {
            ChargingAnimationPreferences.recordEvent(this, "Overlay skipped: permission not granted")
            ChargingAnimationDispatcher.postFallbackNotification(
                this,
                "Grant Display over other apps to show the charging overlay."
            )
            stopOverlayAndSelf()
            return START_NOT_STICKY
        }
        if (overlay != null) {
            removeOverlayViewOnly()
        }
        showOverlay(isPreview = forcePreview)
        return if (!forcePreview && shouldKeep) START_STICKY else START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val prefs = getSharedPreferences(ChargingAnimationPreferences.PREFS_NAME, MODE_PRIVATE)
        val bgMonitoring = prefs.getBoolean("background_monitoring", false)
        val enabled = ChargingAnimationPreferences.isEnabled(prefs)
        val keepAlive = ChargingAnimationPreferences.isKeepWatcherAlive(prefs)
        if (!bgMonitoring && ChargingAnimationDispatcher.shouldStayInStandby(enabled, isPowerConnected(), keepAlive)) {
            ChargingAnimationDispatcher.scheduleServiceRestart(
                this,
                ChargingOverlayService::class.java,
                ACTION_STANDBY,
                requestCode = 902
            )
            ChargingAnimationPreferences.recordEvent(this, "App swiped from Recents — scheduled standby restart")
        }
        super.onTaskRemoved(rootIntent)
    }

    private fun isPowerConnected(): Boolean {
        val battery = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val status = battery?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val plugged = battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        return status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL ||
            plugged != 0
    }

    private fun buildForegroundNotification(standby: Boolean = false, isPlugged: Boolean = isPowerConnected()): Notification {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(
            NotificationChannel(FOREGROUND_CHANNEL, "Charging display", NotificationManager.IMPORTANCE_LOW)
        )
        val open = PendingIntent.getActivity(
            this,
            821,
            Intent(this, ChargingAnimationActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val title = when {
            standby && isPlugged -> "Charging animation ready"
            standby -> "Charging watcher active"
            else -> "VoltPulse charging display is active"
        }
        val text = when {
            standby && isPlugged -> "Tap to show • will reappear on next lock/wake or replug"
            standby -> "Watching for charger plug-in in background"
            else -> "Tap to open the full animation"
        }
        return Notification.Builder(this, FOREGROUND_CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_idle_charging)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .build()
    }

    private fun updateForegroundNotification(standby: Boolean, isPlugged: Boolean = isPowerConnected()) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(FOREGROUND_ID, buildForegroundNotification(standby = standby, isPlugged = isPlugged))
    }

    private fun showOverlay(isPreview: Boolean) {
        if (overlay != null) return
        val prefs = getSharedPreferences(ChargingAnimationPreferences.PREFS_NAME, MODE_PRIVATE)
        val style = ChargingAnimationStyle.fromName(prefs.getString(ChargingAnimationPreferences.KEY_STYLE, null))
        styleTitle = style.title
        val sticky = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = parseBatteryLevel(sticky) ?: 0

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(28, 48, 28, 36)
            setBackgroundColor(0xF205070A.toInt())
            isClickable = true
            setOnClickListener {
                if (!isPreviewActive && isPowerConnected()) {
                    ChargingAnimationDispatcher.onDismissedForNow(this@ChargingOverlayService)
                } else {
                    stopOverlayAndSelf()
                }
            }
        }
        root.addView(TextView(this).apply {
            text = if (isPreview) "VOLTPULSE  •  OVERLAY PREVIEW" else "VOLTPULSE  •  CHARGING"
            textSize = 12f
            letterSpacing = 0.18f
            gravity = Gravity.CENTER
            setTextColor(0xFF94A3B8.toInt())
        }, LinearLayout.LayoutParams(-1, -2))
        animation = ChargingAnimationView(this, style).apply { this.level = level }
        root.addView(animation, LinearLayout.LayoutParams(-1, 0, 1f))
        levelText = TextView(this).apply {
            text = "$level%  •  $styleTitle"
            textSize = 22f
            gravity = Gravity.CENTER
            setTextColor(0xFFFFFFFF.toInt())
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        statusText = TextView(this).apply {
            text = if (isPreview) "Overlay test active" else parseChargingStatusLabel(sticky)
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(0xFF94A3B8.toInt())
            setPadding(0, 8, 0, 0)
        }
        root.addView(levelText, LinearLayout.LayoutParams(-1, -2))
        root.addView(statusText, LinearLayout.LayoutParams(-1, -2))
        root.addView(TextView(this).apply {
            text = if (isPreview) "Tap anywhere to close" else "Tap anywhere to hide for now"
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(0xFF34D399.toInt())
            setPadding(0, 22, 0, 0)
        }, LinearLayout.LayoutParams(-1, -2))

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
            if (Build.VERSION.SDK_INT >= 28) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        try {
            windowManager?.addView(root, params)
            overlay = root
            isStandbyActive = false
            uiHandler.removeCallbacks(clearKeepScreenOn)
            uiHandler.postDelayed(clearKeepScreenOn, KEEP_SCREEN_ON_TIMEOUT_MS)
            // Delay power check so stale sticky ACTION_BATTERY_CHANGED right at plug-in
            // never kills a legitimate on-screen overlay.
            uiHandler.removeCallbacks(verifyPowerConnected)
            if (!isPreview) {
                uiHandler.postDelayed(verifyPowerConnected, INITIAL_POWER_GRACE_MS)
            }
            ensureReceiverRegistered()
            @Suppress("DEPRECATION")
            val power = getSystemService(POWER_SERVICE) as PowerManager
            wakeLock = power.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
                "VoltPulse:ChargingOverlay"
            ).apply {
                setReferenceCounted(false)
                acquire(3500L)
            }
            ChargingAnimationPreferences.recordEvent(
                this,
                if (isPreview) "Overlay preview displayed ($styleTitle)" else "Overlay displayed ($styleTitle)"
            )
        } catch (e: Exception) {
            ChargingAnimationPreferences.recordEvent(this, "Overlay addView failed (${e.javaClass.simpleName}: ${e.message})")
            ChargingAnimationDispatcher.postFallbackNotification(
                this,
                "Overlay blocked by system (${e.javaClass.simpleName}). Tap to open charging animation."
            )
            stopOverlayAndSelf()
        }
    }

    private fun updateOverlayBattery(intent: Intent) {
        val level = parseBatteryLevel(intent) ?: return
        animation?.level = level
        levelText?.text = "$level%  •  $styleTitle"
        statusText?.text = if (isPreviewActive) "Overlay test active" else parseChargingStatusLabel(intent)
    }

    private fun removeOverlayViewOnly() {
        uiHandler.removeCallbacks(clearKeepScreenOn)
        uiHandler.removeCallbacks(verifyPowerConnected)
        runCatching { overlay?.let { windowManager?.removeView(it) } }
        overlay = null
        animation?.stop()
        animation = null
        levelText = null
        statusText = null
    }

    private fun stopOverlayAndSelf() {
        isStandbyActive = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        uiHandler.removeCallbacks(clearKeepScreenOn)
        uiHandler.removeCallbacks(verifyPowerConnected)
        if (receiverRegistered) {
            runCatching { unregisterReceiver(batteryReceiver) }
            receiverRegistered = false
        }
        runCatching {
            wakeLock?.takeIf { it.isHeld }?.release()
        }
        wakeLock = null
        removeOverlayViewOnly()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    companion object {
        const val ACTION_SHOW = "com.voltpulse.app.action.SHOW_CHARGING_OVERLAY"
        const val ACTION_PREVIEW = "com.voltpulse.app.action.PREVIEW_CHARGING_OVERLAY"
        const val ACTION_STANDBY = "com.voltpulse.app.action.STANDBY_CHARGING_OVERLAY"
        const val ACTION_STOP = "com.voltpulse.app.action.STOP_CHARGING_OVERLAY"
        const val FOREGROUND_ID = 83
        const val FOREGROUND_CHANNEL = "volt_pulse_charging_overlay_service"
        private const val KEEP_SCREEN_ON_TIMEOUT_MS = 30_000L
        private const val INITIAL_POWER_GRACE_MS = 2_500L
        private const val DISCONNECT_GRACE_MS = 700L
    }
}
