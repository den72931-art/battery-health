package com.voltpulse.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper

class BatteryMonitorService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var store: HistoryStore
    private lateinit var prefs: android.content.SharedPreferences
    private var lastSource = "Battery"

    private val sampler = object : Runnable {
        override fun run() {
            if (!prefs.getBoolean("background_monitoring", false)) {
                stopSelf()
                return
            }
            val snapshot = BatterySnapshot.read(this@BatteryMonitorService)
            val now = System.currentTimeMillis()
            store.addSample(snapshot, now)
            val mode = when {
                snapshot.status == "Charging" && snapshot.source != "Battery" -> "Charging"
                snapshot.status == "Discharging" && snapshot.source == "Battery" -> "Discharging"
                else -> null
            }
            store.syncSession(now, snapshot.level, mode)
            lastSource = snapshot.source
            prefs.edit().putString("last_source", lastSource).apply()
            if (prefs.getBoolean("alerts_enabled", true)) checkAlerts(snapshot)
            updateNotification(snapshot)
            handler.postDelayed(this, 30_000L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        store = HistoryStore(this)
        prefs = getSharedPreferences("volt_pulse_settings", MODE_PRIVATE)
        lastSource = prefs.getString("last_source", "Battery") ?: "Battery"
        createChannel()
        startForeground(NOTIFICATION_ID, buildNotification("Monitoring battery in background"))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        handler.removeCallbacks(sampler)
        handler.post(sampler)
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(sampler)
        if (::store.isInitialized) store.close()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "VoltPulse background monitoring", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    private fun buildNotification(message: String): Notification {
        return if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_lock_idle_charging)
                .setContentTitle("VoltPulse is monitoring")
                .setContentText(message)
                .setOngoing(true)
                .build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
                .setSmallIcon(android.R.drawable.ic_lock_idle_charging)
                .setContentTitle("VoltPulse is monitoring")
                .setContentText(message)
                .setOngoing(true)
                .build()
        }
    }

    private fun updateNotification(snapshot: BatterySnapshot) {
        val level = snapshot.level?.let { "$it%" } ?: "Level unavailable"
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, buildNotification("$level • ${snapshot.status}"))
    }

    private fun checkAlerts(snapshot: BatterySnapshot) {
        val level = snapshot.level ?: return
        val charge = prefs.getBoolean("charge_alarm", true) &&
            snapshot.status == "Charging" && level >= prefs.getInt("charge_target", 80)
        val low = prefs.getBoolean("low_alarm", true) &&
            snapshot.status == "Discharging" && level <= prefs.getInt("low_target", 20)
        val hot = prefs.getBoolean("heat_alarm", true) &&
            (snapshot.temperatureC ?: 0.0) >= prefs.getInt("heat_target", 45)
        edgeAlert(1, charge, "Charge target reached", "Battery is at $level%.")
        edgeAlert(2, low, "Low battery", "Battery has dropped to $level%.")
        edgeAlert(3, hot, "Battery temperature high", "Temperature crossed your configured threshold.")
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
