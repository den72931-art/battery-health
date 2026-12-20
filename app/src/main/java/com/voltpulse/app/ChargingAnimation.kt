package com.voltpulse.app

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.animation.ValueAnimator
import android.view.animation.LinearInterpolator
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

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

class ChargingAnimationActivity : Activity() {
    private lateinit var animationView: ChargingAnimationView
    private lateinit var levelLabel: TextView
    private lateinit var statusLabel: TextView
    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_BATTERY_CHANGED) updateBattery(intent)
            if (intent?.action == Intent.ACTION_POWER_DISCONNECTED) finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = 0xFF05070A.toInt()
        window.navigationBarColor = 0xFF05070A.toInt()
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or android.view.WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY)
        val prefs = getSharedPreferences("volt_pulse_settings", MODE_PRIVATE)
        val style = intent.getStringExtra("preview_style")?.let { ChargingAnimationStyle.fromName(it) }
            ?: ChargingAnimationStyle.fromName(prefs.getString("charging_animation_style", null))
        val previewMode = intent.getBooleanExtra("preview_mode", false)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(24, 32, 24, 28)
            setBackgroundColor(0xFF05070A.toInt())
        }
        root.addView(TextView(this).apply {
            text = if (previewMode) "VOLTPULSE • ANIMATION PREVIEW" else "VOLTPULSE • CHARGING"
            textSize = 12f
            letterSpacing = 0.18f
            setTextColor(0xFF94A3B8.toInt())
            gravity = Gravity.CENTER
        })
        animationView = ChargingAnimationView(this, style)
        root.addView(animationView, LinearLayout.LayoutParams(-1, 0, 1f))
        levelLabel = TextView(this).apply {
            text = "--%"
            textSize = 34f
            setTextColor(-1)
            gravity = Gravity.CENTER
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        statusLabel = TextView(this).apply {
            text = if (previewMode) "Live preview • real battery level" else "Connect charger to begin"
            textSize = 14f
            setTextColor(0xFF34D399.toInt())
            gravity = Gravity.CENTER
        }
        root.addView(levelLabel)
        root.addView(statusLabel)
        root.addView(TextView(this).apply {
            text = style.title + "  •  Tap back to close"
            textSize = 11f
            setTextColor(0xFF64748B.toInt())
            gravity = Gravity.CENTER
            setPadding(0, 18, 0, 0)
        })
        setContentView(root)
        val filter = android.content.IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }
        @Suppress("DEPRECATION")
        registerReceiver(batteryReceiver, filter)
    }

    private fun updateBattery(intent: Intent) {
        val raw = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        val level = if (raw >= 0 && scale > 0) (raw * 100 / scale).coerceIn(0, 100) else null
        val status = when (intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)) {
            BatteryManager.BATTERY_STATUS_FULL -> "Battery full"
            BatteryManager.BATTERY_STATUS_CHARGING -> "Charging in progress"
            else -> "Power connected"
        }
        levelLabel.text = level?.let { "$it%" } ?: "--%"
        statusLabel.text = status
        animationView.level = level ?: 0
    }

    override fun onDestroy() {
        try { unregisterReceiver(batteryReceiver) } catch (_: Exception) { }
        animationView.stop()
        super.onDestroy()
    }
}

class ChargingAnimationView(context: Context, private val style: ChargingAnimationStyle) : View(context) {
    var level: Int = 50
        set(value) { field = value.coerceIn(0, 100); invalidate() }
    private var phase = 0f
    private val animator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 2400L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener { phase = it.animatedValue as Float; invalidate() }
    }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val green = 0xFF34D399.toInt()
    private val cyan = 0xFF38BDF8.toInt()
    private val white = 0xFFE2E8F0.toInt()
    private val muted = 0xFF263244.toInt()

    override fun onAttachedToWindow() { super.onAttachedToWindow(); animator.start() }
    override fun onDetachedFromWindow() { animator.cancel(); super.onDetachedFromWindow() }
    fun stop() { animator.cancel() }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val radius = (width.coerceAtMost(height) * 0.27f).coerceAtLeast(48f)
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

    private fun stroke(color: Int, width: Float): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color; style = Paint.Style.STROKE; strokeWidth = width; strokeCap = Paint.Cap.ROUND
    }
    private fun fill(color: Int): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; style = Paint.Style.FILL }

    private fun drawClassic(c: Canvas, x: Float, y: Float, r: Float) {
        p.set(fill(green).apply { alpha = (35 + 35 * (0.5 + 0.5 * sin(phase * 2 * PI)).toInt()).coerceIn(20, 90) })
        c.drawCircle(x, y, r * (1.35f + 0.08f * sin(phase * 2 * PI).toFloat()), p)
        c.drawRoundRect(RectF(x-r*.62f,y-r*.42f,x+r*.62f,y+r*.42f),r*.12f,r*.12f,stroke(white,6f))
        c.drawRoundRect(RectF(x-r*.52f,y-r*.32f,x-r*.52f+r*1.04f*level/100f,y+r*.32f),r*.08f,r*.08f,fill(green))
        drawBolt(c,x,y,r*.34f)
    }
    private fun drawFuturistic(c: Canvas, x: Float, y: Float, r: Float) {
        c.drawCircle(x,y,r,stroke(muted,12f))
        val rect=RectF(x-r,y-r,x+r,y+r)
        c.drawArc(rect,-90f+360f*phase,270f,false,stroke(cyan,10f))
        c.drawArc(RectF(x-r*.78f,y-r*.78f,x+r*.78f,y+r*.78f),90f-360f*phase,level*3.6f,false,stroke(green,7f))
        drawBolt(c,x,y,r*.32f)
    }
    private fun drawBattery(c: Canvas, x: Float, y: Float, r: Float) {
        val body=RectF(x-r*.62f,y-r*.42f,x+r*.62f,y+r*.42f)
        c.drawRoundRect(body,r*.12f,r*.12f,stroke(white,7f))
        c.drawRoundRect(RectF(x-r*.18f,y-r*.5f,x+r*.18f,y-r*.42f),5f,5f,fill(white))
        val fillWidth=(body.width()-16f)*level/100f
        c.drawRoundRect(RectF(body.left+8f,body.top+8f,body.left+8f+fillWidth,body.bottom-8f),8f,8f,fill(green))
        drawBolt(c,x,y,r*.28f)
    }
    private fun drawBubbles(c: Canvas, x: Float, y: Float, r: Float) {
        for(i in 0 until 12){
            val a=i*0.71f
            val yy=y+r*1.25f-((phase*1.8f+i*.13f)%1f)*r*2.5f
            val xx=x+sin(a+phase*2*PI).toFloat()*r*.85f
            val size=r*(.045f+(i%3)*.018f)
            c.drawCircle(xx,yy,size,fill(if(i%2==0)green else cyan).apply{alpha=150})
        }
        c.drawCircle(x,y,r*.62f,stroke(white,5f))
        c.drawCircle(x,y,r*.48f,stroke(green,8f))
        drawBolt(c,x,y,r*.3f)
    }
    private fun drawLiquid(c: Canvas, x: Float, y: Float, r: Float) {
        val rect=RectF(x-r*.62f,y-r*.75f,x+r*.62f,y+r*.75f)
        c.drawRoundRect(rect,r*.18f,r*.18f,stroke(white,6f))
        val top=rect.bottom-(rect.height()-12f)*level/100f
        val path=Path().apply{
            moveTo(rect.left+7f,top)
            for(i in 0..24){val px=rect.left+7f+(rect.width()-14f)*i/24f;val py=top+sin(i*.45+phase*2*PI).toFloat()*8f;lineTo(px,py)}
            lineTo(rect.right-7f,rect.bottom-7f);lineTo(rect.left+7f,rect.bottom-7f);close()
        }
        c.drawPath(path,fill(green))
        drawBolt(c,x,y,r*.28f)
    }
    private fun drawEnergy(c: Canvas, x: Float, y: Float, r: Float) {
        c.drawCircle(x,y,r,stroke(muted,5f))
        c.drawArc(RectF(x-r,y-r,x+r,y+r),-90f,level*3.6f,false,stroke(green,8f))
        for(i in 0 until 18){
            val a=(i/18f+phase)*2*PI
            val px=x+cos(a).toFloat()*r
            val py=y+sin(a).toFloat()*r
            c.drawCircle(px,py,if(i%3==0)6f else 3.5f,fill(if(i%2==0)cyan else green))
        }
        drawBolt(c,x,y,r*.28f)
    }
    private fun drawMinimal(c: Canvas, x: Float, y: Float, r: Float) {
        c.drawCircle(x,y,r*.86f,stroke(muted,8f))
        c.drawArc(RectF(x-r*.86f,y-r*.86f,x+r*.86f,y+r*.86f),-90f,level*3.6f,false,stroke(green,8f))
        val t=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=white;textSize=r*.42f;textAlign=Paint.Align.CENTER;typeface=android.graphics.Typeface.DEFAULT_BOLD}
        c.drawText("$level%",x,y+r*.14f,t)
    }
    private fun drawMascot(c: Canvas, x: Float, y: Float, r: Float) {
        val bob=sin(phase*2*PI).toFloat()*r*.06f
        c.drawCircle(x,y+bob,r*.68f,fill(0xFFFFD166.toInt()))
        c.drawCircle(x-r*.22f,y-r*.10f+bob,r*.07f,fill(0xFF172033.toInt()))
        c.drawCircle(x+r*.22f,y-r*.10f+bob,r*.07f,fill(0xFF172033.toInt()))
        c.drawArc(RectF(x-r*.22f,y+bob,x+r*.22f,y+r*.32f+bob),10f,160f,false,stroke(0xFF172033.toInt(),5f))
        c.drawRoundRect(RectF(x-r*.58f,y+r*.72f,x+r*.58f,y+r*.82f),12f,12f,fill(muted))
        c.drawRoundRect(RectF(x-r*.58f,y+r*.72f,x-r*.58f+r*1.16f*level/100f,y+r*.82f),12f,12f,fill(green))
        c.drawCircle(x+r*.78f,y-r*.55f,8f,fill(cyan).apply{alpha=(100+155*phase).toInt().coerceIn(0,255)})
    }
    private fun drawBolt(c: Canvas, x: Float, y: Float, r: Float) {
        val path=Path().apply{moveTo(x+r*.12f,y-r);lineTo(x-r*.42f,y+r*.05f);lineTo(x-r*.05f,y+r*.05f);lineTo(x-r*.16f,y+r);lineTo(x+r*.42f,y-r*.12f);lineTo(x+r*.08f,y-r*.12f);close()}
        c.drawPath(path,fill(0xFFFFFFFF.toInt()))
    }
}

class ChargingAnimationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_POWER_CONNECTED) return
        val prefs = context.getSharedPreferences("volt_pulse_settings", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("charging_animation_enabled", true)) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Charging animation", NotificationManager.IMPORTANCE_DEFAULT))
        }
        val open = Intent(context, ChargingAnimationActivity::class.java)
        val pending = PendingIntent.getActivity(context, 820, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(context, CHANNEL_ID).setSmallIcon(android.R.drawable.ic_lock_idle_charging)
                .setContentTitle("VoltPulse charging animation").setContentText("Tap to open your selected charging animation")
                .setContentIntent(pending).setAutoCancel(true).build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(context).setSmallIcon(android.R.drawable.ic_lock_idle_charging)
                .setContentTitle("VoltPulse charging animation").setContentText("Tap to open your selected charging animation")
                .setContentIntent(pending).setAutoCancel(true).build()
        }
        manager.notify(NOTIFICATION_ID, notification)
    }
    companion object {
        const val CHANNEL_ID = "volt_pulse_charging_animation"
        const val NOTIFICATION_ID = 82
    }
}
