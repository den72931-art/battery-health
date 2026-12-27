package com.voltpulse.app

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder

class BatteryMonitorService : Service() {
    private lateinit var workerThread: HandlerThread
    private lateinit var workerHandler: Handler
    private lateinit var store: HistoryStore
    private lateinit var prefs: SharedPreferences
    private var lastSource = "Battery"
    private var lastRecordedLevel: Int? = null
    private var lastRecordedStatus: String? = null
    private var lastRecordedAtMs = 0L
    private var powerReceiverRegistered = false

    private val powerReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_POWER_CONNECTED, Intent.ACTION_POWER_DISCONNECTED -> {
                    ChargingAnimationDispatcher.handlePowerEvent(context, intent.action, trigger = "monitor-service")
                    if (::workerHandler.isInitialized) {
                        workerHandler.post { recordSample(force = true) }
                    }
                }
                Intent.ACTION_BATTERY_CHANGED -> {
                    ChargingAnimationDispatcher.handleBatteryChanged(context, intent, trigger = "monitor-battery-changed")
                    if (::workerHandler.isInitialized) {
                        workerHandler.post { recordSample(force = false) }
                    }
                }
                Intent.ACTION_SCREEN_OFF -> ChargingAnimationDispatcher.onScreenOff(context)
                Intent.ACTION_SCREEN_ON -> ChargingAnimationDispatcher.onScreenOn(context, trigger = "monitor-screen-on")
            }
        }
    }

    private val sampler = object : Runnable {
        override fun run() {
            if (!prefs.getBoolean("background_monitoring", false)) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return
            }
            recordSample(force = true)
            workerHandler.postDelayed(this, 30_000L)
        }
    }

    private fun recordSample(force: Boolean) {
        if (!prefs.getBoolean("background_monitoring", false)) return
        ChargingAnimationPreferences.recordHeartbeat(this, "monitor")
        val snapshot = BatterySnapshot.read(this@BatteryMonitorService)
        val now = System.currentTimeMillis()
        val stateChanged = snapshot.level != lastRecordedLevel ||
            snapshot.status != lastRecordedStatus ||
            snapshot.source != lastSource
        val elapsedOk = now - lastRecordedAtMs >= if (stateChanged) 10_000L else 25_000L
        if (!force && !elapsedOk) return

        runCatching {
            store.addSample(snapshot, now)
            val mode = when {
                snapshot.status == "Charging" && snapshot.source != "Battery" -> "Charging"
                snapshot.status == "Discharging" && snapshot.source == "Battery" -> "Discharging"
                else -> null
            }
            store.syncSession(now, snapshot.level, mode)
        }
        lastRecordedLevel = snapshot.level
        lastRecordedStatus = snapshot.status
        lastRecordedAtMs = now
        lastSource = snapshot.source
        prefs.edit().putString("last_source", lastSource).apply()
        if (prefs.getBoolean("alerts_enabled", true)) checkAlerts(snapshot)
        updateNotification(snapshot)
    }

    override fun onCreate() {
        super.onCreate()
        workerThread = HandlerThread("VoltPulseMonitorWorker").apply { start() }
        workerHandler = Handler(workerThread.looper)
        store = HistoryStore(this)
        prefs = getSharedPreferences(ChargingAnimationPreferences.PREFS_NAME, MODE_PRIVATE)
        lastSource = prefs.getString("last_source", "Battery") ?: "Battery"
        createChannels()
        startForeground(NOTIFICATION_ID, buildNotification("Monitoring battery in background"))
        registerPowerReceiver()
        ChargingAnimationPreferences.recordHeartbeat(this, "monitor-start")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIFICATION_ID, buildNotification("Monitoring battery in background"))
        if (!prefs.getBoolean("background_monitoring", false)) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent == null) {
            ChargingAnimationPreferences.recordEvent(this, "Monitor restarted by Android after process kill")
        }
        ChargingAnimationPreferences.recordHeartbeat(this, "monitor")
        workerHandler.removeCallbacks(sampler)
        workerHandler.post(sampler)
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        if (::prefs.isInitialized && prefs.getBoolean("background_monitoring", false)) {
            ChargingAnimationDispatcher.scheduleServiceRestart(
                this,
                BatteryMonitorService::class.java,
                action = null,
                requestCode = 901
            )
            ChargingAnimationPreferences.recordEvent(this, "Task swiped away — scheduled monitor restart")
        }
    }

    override fun onDestroy() {
        if (::workerHandler.isInitialized) workerHandler.removeCallbacks(sampler)
        if (powerReceiverRegistered) {
            runCatching { unregisterReceiver(powerReceiver) }
            powerReceiverRegistered = false
        }
        if (::workerThread.isInitialized) workerThread.quitSafely()
        if (::store.isInitialized) store.close()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun registerPowerReceiver() {
        if (powerReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(powerReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(powerReceiver, filter)
        }
        powerReceiverRegistered = true
    }

    private fun createChannels() {
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "VoltPulse background monitoring", NotificationManager.IMPORTANCE_LOW)
        )
        manager.createNotificationChannel(
            NotificationChannel(ALERT_CHANNEL_ID, "VoltPulse alerts", NotificationManager.IMPORTANCE_DEFAULT)
        )
    }

    private fun buildNotification(message: String): Notification =
        Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_charging)
            .setContentTitle("VoltPulse is monitoring")
            .setContentText(message)
            .setOngoing(true)
            .build()

    private fun updateNotification(snapshot: BatterySnapshot) {
        val level = snapshot.level?.let { "$it%" } ?: "Level unavailable"
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, buildNotification("$level • ${snapshot.status}"))
    }

    private fun checkAlerts(snapshot: BatterySnapshot) {
        val canNotify = Build.VERSION.SDK_INT < 33 ||
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (!canNotify) return

        val level = snapshot.level
        val charge = level != null && prefs.getBoolean("charge_alarm", true) &&
            snapshot.status == "Charging" && level >= prefs.getInt("charge_target", 80)
        val low = level != null && prefs.getBoolean("low_alarm", true) &&
            snapshot.status == "Discharging" && level <= prefs.getInt("low_target", 20)
        val heatTarget = prefs.getInt("heat_target", 45)
        val hot = prefs.getBoolean("heat_alarm", true) &&
            snapshot.temperatureC?.let { it >= heatTarget } == true

        if (level != null) {
            edgeAlert(1, charge, "Charge target reached", "Battery is at $level%.")
            edgeAlert(2, low, "Low battery", "Battery has dropped to $level%.")
        }
        edgeAlert(3, hot, "Battery temperature high", "Temperature crossed your configured threshold (${heatTarget}°C).")
    }

    private fun edgeAlert(id: Int, active: Boolean, title: String, message: String) {
        val key = "alert_active_$id"
        val wasActive = prefs.getBoolean(key, false)
        if (active && !wasActive) {
            val notification = Notification.Builder(this, ALERT_CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_lock_idle_charging)
                .setContentTitle(title)
                .setContentText(message)
                .setAutoCancel(true)
                .build()
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(id, notification)
        }
        if (active != wasActive) prefs.edit().putBoolean(key, active).apply()
    }

    companion object {
        const val CHANNEL_ID = "volt_pulse_monitor"
        const val ALERT_CHANNEL_ID = "volt_pulse_alerts"
        const val NOTIFICATION_ID = 40
    }
}
