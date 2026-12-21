package com.voltpulse.app

import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.voltpulse.app.diagnostics.BatteryDiagnosticsRepository
import com.voltpulse.app.ui.BatteryUiState
import com.voltpulse.app.ui.BatteryViewModel
import kotlinx.coroutines.launch
import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.*
import java.io.ByteArrayOutputStream
import java.text.DateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    private val handler=Handler(Looper.getMainLooper())
    private lateinit var content:LinearLayout
    private val tabViews=linkedMapOf<String,TextView>()
    private lateinit var store:HistoryStore
    private lateinit var prefs:android.content.SharedPreferences
    private lateinit var diagnosticsRepository: BatteryDiagnosticsRepository
    private lateinit var viewModel: BatteryViewModel
    private var uiState = BatteryUiState()
    private var lastSource="Battery"
    private var lastSampleAt=0L
    private var testMinutes=5
    private var testStart=0L
    private var testEnd=0L
    private var testStartLevel:Int?=null
    private var testing=false
    private val ticker=object:Runnable {
        override fun run() {
            if(!isFinishing) {
                val s=BatterySnapshot.read(this@MainActivity)
                if(!prefs.getBoolean("background_monitoring",false)) {
                    val now=System.currentTimeMillis()
                    if(now-lastSampleAt>=30_000L){store.addSample(s,now);lastSampleAt=now}
                    val mode=when {
                        s.status=="Charging" && s.source!="Battery" -> "Charging"
                        s.status=="Discharging" && s.source=="Battery" -> "Discharging"
                        else -> null
                    }
                    store.syncSession(now,s.level,mode)
                    lastSource=s.source
                    prefs.edit().putString("last_source",lastSource).apply()
                    if(prefs.getBoolean("alerts_enabled",true)) checkAlerts(s)
                }
                if(testing && System.currentTimeMillis()>=testEnd) stopTest()
                viewModel.updateSnapshot(s)
                handler.postDelayed(this,5000)
            }
        }
    }
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        store=HistoryStore(this)
        diagnosticsRepository=BatteryDiagnosticsRepository.createDefault(this)
        viewModel=ViewModelProvider(this)[BatteryViewModel::class.java]
        uiState=viewModel.uiState.value
        prefs=getSharedPreferences("volt_pulse_settings",MODE_PRIVATE)
        lastSource=prefs.getString("last_source","Battery") ?: "Battery"
        window.statusBarColor=0xFF05070A.toInt()
        window.navigationBarColor=0xFF05070A.toInt()
        if(Build.VERSION.SDK_INT>=26) (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(
            NotificationChannel("volt_pulse_alerts","VoltPulse alerts",NotificationManager.IMPORTANCE_DEFAULT))
        if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS),701)
        buildUi()
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { state -> renderState(state) }
            }
        }
        viewModel.updateSnapshot(BatterySnapshot.read(this))
    }
    override fun onResume(){super.onResume();if(::prefs.isInitialized && uiState.selectedTab=="Settings")render(BatterySnapshot.read(this));handler.removeCallbacks(ticker);handler.post(ticker)}
    override fun onPause(){handler.removeCallbacks(ticker);super.onPause()}
    override fun onDestroy(){handler.removeCallbacks(ticker);store.close();super.onDestroy()}

    private fun checkAlerts(s:BatterySnapshot) {
        if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)return
        val level=s.level ?: return
        val charge=prefs.getBoolean("charge_alarm",true) && s.status=="Charging" && level>=prefs.getInt("charge_target",80)
        val low=prefs.getBoolean("low_alarm",true) && s.status=="Discharging" && level<=prefs.getInt("low_target",20)
        val hot=prefs.getBoolean("heat_alarm",true) && (s.temperatureC ?: 0.0)>=prefs.getInt("heat_target",45)
        edgeAlert(1,charge,"Charge target reached","Battery is at "+level+"%.")
        edgeAlert(2,low,"Low battery","Battery has dropped to "+level+"%.")
        edgeAlert(3,hot,"Battery temperature high","Temperature crossed your configured threshold.")
    }
    private fun edgeAlert(id:Int,active:Boolean,title:String,message:String){
        val key="alert_active_"+id
        val wasActive=prefs.getBoolean(key,false)
        if(active && !wasActive) notifyAlert(id,title,message)
        if(active!=wasActive) prefs.edit().putBoolean(key,active).apply()
    }
    private fun notifyAlert(id:Int,title:String,message:String) {
        val n=android.app.Notification.Builder(this,"volt_pulse_alerts").setSmallIcon(android.R.drawable.ic_lock_idle_charging)
            .setContentTitle(title).setContentText(message).setAutoCancel(true).build()
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(id,n)
    }

    private fun buildUi() {
        val root=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setBackgroundColor(0xFF05070A.toInt())}
        val header=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL;setPadding(dp(18),dp(15),dp(18),dp(12));setBackgroundColor(0xFF0B0E14.toInt())}
        val brand=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
        brand.addView(txt("VoltPulse",22f,0xFFFFFFFF.toInt(),true))
        brand.addView(txt("PRO BATTERY DIAGNOSTICS",9f,0xFF94A3B8.toInt()))
        header.addView(brand,LinearLayout.LayoutParams(0,-2,1f));header.addView(txt("● LIVE",11f,0xFF34D399.toInt()));root.addView(header)
        val tabs=HorizontalScrollView(this).apply{isHorizontalScrollBarEnabled=false}
        val row=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;setPadding(dp(8),dp(6),dp(8),dp(6))}
        tabViews.clear()
        listOf("Dashboard","Health","History","Tests","Settings").forEach { name ->
            val item=TextView(this).apply{
                text=name;textSize=12f;gravity=Gravity.CENTER
                setPadding(dp(14),dp(10),dp(14),dp(10))
                setOnClickListener{
                    viewModel.selectTab(name)
                }
            }
            tabViews[name]=item
            row.addView(item)
        }
        tabs.addView(row);root.addView(tabs)
        updateTabSelection()
        val scroll=ScrollView(this).apply{isFillViewport=true;setPadding(dp(14),dp(8),dp(14),dp(24))}
        content=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL};scroll.addView(content);root.addView(scroll,LinearLayout.LayoutParams(-1,0,1f));setContentView(root)
    }
    private fun updateTabSelection(){
        tabViews.forEach{(name,item)->
            val selected=name==uiState.selectedTab
            item.setTextColor(if(selected)0xFF34D399.toInt() else 0xFF94A3B8.toInt())
            item.background=android.graphics.drawable.GradientDrawable().apply{
                cornerRadius=dp(12).toFloat()
                if(selected){
                    setColor(0xFF123329.toInt())
                    setStroke(dp(1),0xFF10B981.toInt())
                }else{
                    setColor(0x00000000)
                    setStroke(dp(1),0x00000000)
                }
            }
            item.alpha=if(selected)1f else 0.82f
        }
    }
    private fun render(snapshot:BatterySnapshot) {
        viewModel.updateSnapshot(snapshot)
    }
    private fun renderState(state:BatteryUiState) {
        uiState=state
        if(!::content.isInitialized)return
        content.removeAllViews()
        updateTabSelection()
        val snapshot=state.snapshot ?: return
        when(state.selectedTab) {
            "Dashboard" -> dashboard(snapshot)
            "Health" -> health(snapshot)
            "History" -> history()
            "Tests" -> tests(snapshot)
            "Settings" -> settings()
        }
    }
    private fun dashboard(s:BatterySnapshot) {
        val hero=card().apply{gravity=Gravity.CENTER}
        hero.addView(Gauge(this).apply{value=s.level},LinearLayout.LayoutParams(dp(176),dp(176)))
        hero.addView(txt(s.level?.let{"$it% battery"} ?: "Battery level unavailable",21f,0xFFFFFFFF.toInt(),true))
        hero.addView(txt(s.status,13f,0xFF34D399.toInt()));hero.addView(txt(s.source+" • live device reading",11f,0xFF94A3B8.toInt()))
        content.addView(hero,margin())
        val grid=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL}
        val a=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;layoutParams=LinearLayout.LayoutParams(0,-2,1f)}
        val b=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;layoutParams=LinearLayout.LayoutParams(0,-2,1f)}
        a.addView(metric("Current",s.currentMa?.let{"%.0f mA".format(it)} ?: "Unavailable","Battery current sensor"))
        a.addView(metric("Temperature",s.temperatureC?.let{v->val t=if(uiState.useFahrenheit)v*9/5+32 else v;"%.1f °%s".format(t,if(uiState.useFahrenheit)"F" else "C")} ?: "Unavailable","Tap to toggle °C / °F").apply{setOnClickListener{viewModel.toggleTemperatureUnit()}})
        b.addView(metric("Voltage",s.voltageMv?.let{"%.3f V".format(it/1000.0)} ?: "Unavailable","Battery voltage"))
        b.addView(metric("Power",s.powerW?.let{"%.2f W".format(it)} ?: "Unavailable","Calculated current × voltage"))
        grid.addView(a);grid.addView(b);content.addView(grid,margin())
        content.addView(metric("Technology",s.technology ?: "Unavailable","Device-reported chemistry"),margin())
        content.addView(metric("Android-reported fault flag",if(s.health=="Good") "No fault reported" else s.health,"System status only; not a battery-health test or rating"),margin())
        content.addView(metric("Charge counter",s.chargeCounterUah?.let{"%.0f mAh".format(it/1000.0)} ?: "Unavailable","Not full-charge capacity"),margin())
        val trend=recentRate(s)
        if(s.status=="Charging"){
            val target=prefs.getInt("charge_target",80)
            val eta=trend?.let{rate->if(rate>0.05 && s.level!=null) formatDuration((((target-s.level!!).coerceAtLeast(0))/rate*3600000.0).toLong()) else "Insufficient data"} ?: "Collecting data"
            content.addView(metric("Estimated time to $target%",eta,"Trend-based estimate; requires at least 5 minutes of stable charging"),margin())
            content.addView(metric("Charging speed",trend?.let{"%.1f%% per hour".format(it)} ?: "Insufficient data","Based on recent battery-level change; not charger wattage"),margin())
        }else if(s.status=="Discharging"){
            content.addView(metric("Drain rate",trend?.let{"%.1f%% per hour".format(-it)} ?: "Insufficient data","Based on recent battery-level change"),margin())
            val remaining=trend?.let{rate->if(rate < -0.05 && s.level!=null) formatDuration((s.level!! / -rate * 3600000.0).toLong()) else "Insufficient data"} ?: "Collecting data"
            content.addView(metric("Estimated time remaining",remaining,"Trend-based estimate; varies with usage and signal"),margin())
        }else{
            content.addView(metric("Charge / drain estimate","Unavailable","Connect or disconnect power to begin a trend"),margin())
        }
    }
    private fun recentRate(snapshot:BatterySnapshot):Double?{
        val expectedSource=if(snapshot.status=="Charging") snapshot.source else "Battery"
        val points=store.samples(1).filter{it.source==expectedSource && it.status==snapshot.status && it.level>=0}
        if(points.size<2)return null
        val newest=points.last()
        val cutoff=newest.time-45L*60_000L
        val recent=points.filter{it.time>=cutoff}
        if(recent.size<2)return null
        val first=recent.first()
        val hours=(newest.time-first.time)/3_600_000.0
        if(hours < 5.0/60.0)return null
        val delta=(newest.level-first.level).toDouble()
        if(kotlin.math.abs(delta)<1.0)return null
        return delta/hours
    }
    private fun formatDuration(ms:Long):String{
        if(ms<=0L)return "Reached"
        val minutes=(ms/60_000L).coerceAtMost(9999L)
        val hours=minutes/60L
        val remainder=minutes%60L
        return if(hours>0) "${hours}h ${remainder}m" else "${remainder}m"
    }
    private fun health(s:BatterySnapshot) {
        val diagnostics = diagnosticsRepository.read()
        val bmsDesignCapacity = diagnostics.designCapacityUah.value
        val bmsFullChargeCapacity = diagnostics.fullChargeCapacityUah.value
        val hardwareCycleCount = diagnostics.cycleCount.value
        val testStart = prefs.getLong("capacity_test_start", 0L)
        val testEnd = prefs.getLong("capacity_test_end", 0L)
        val estimate = if (testStart > 0L && testEnd > testStart) {
            BatteryHealthDiagnostics.estimateFullChargeCapacity(store.samplesSince(testStart), testStart, testEnd)
        } else null
        val fullCapacity = bmsFullChargeCapacity ?: estimate?.fullChargeCapacityUah
        val manualDesignCapacity = prefs.getLong("manual_design_capacity_mah", 0L)
            .takeIf { it in 100L..30000L }?.times(1000L)
        val designCapacity = bmsDesignCapacity ?: manualDesignCapacity
        val healthPercent = BatteryHealthDiagnostics.healthPercent(designCapacity, fullCapacity)
        val fullSource = when {
            bmsFullChargeCapacity != null -> "Direct device reading • " + diagnostics.fullChargeCapacityUah.source
            diagnostics.fullChargeCapacityUah.status.name == "PERMISSION_REQUIRED" -> "OEM diagnostic permission required"
            estimate != null -> "VoltPulse estimate • " + estimate.socSpanPercent + "% SOC span, " + estimate.sampleCount + " samples"
            else -> "Not available • complete a supported measurement"
        }
        val designSource = when {
            bmsDesignCapacity != null -> "Device reported"
            manualDesignCapacity != null -> "Manually entered rated capacity"
            else -> "Enter rated capacity from official specifications"
        }
        val healthBasis = when {
            bmsFullChargeCapacity != null -> "Based on direct device capacity readings"
            estimate != null -> "Based on a discharge-test estimate"
            else -> "A reliable capacity reading is not available yet"
        }

        content.addView(title("Battery health diagnostics"))

        // Primary summary: never show a health score unless both capacities are valid.
        val hero = card()
        hero.addView(txt("BATTERY STATE OF HEALTH", 10f, 0xFF94A3B8.toInt(), true))
        val heroRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val heroInfo = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        heroInfo.addView(txt(healthPercent?.let { "$it%" } ?: "Not measured", 30f, 0xFFFFFFFF.toInt(), true))
        heroInfo.addView(txt(
            if (healthPercent != null) "Capacity ratio" else "Waiting for reliable capacity data",
            12f, 0xFFCBD5E1.toInt()
        ))
        heroInfo.addView(txt(healthBasis, 10f, 0xFF94A3B8.toInt()))
        heroRow.addView(heroInfo, LinearLayout.LayoutParams(0, -2, 1f))
        heroRow.addView(Gauge(this).apply { value = healthPercent },
            LinearLayout.LayoutParams(dp(112), dp(112)))
        hero.addView(heroRow)
        hero.addView(txt(
            "This is a capacity-based estimate, not a laboratory certification or Android fault rating.",
            10f, 0xFF94A3B8.toInt()
        ))
        content.addView(hero, margin())

        content.addView(title("Capacity overview"))
        val capacityRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        capacityRow.addView(metric(
            "Rated capacity",
            designCapacity?.let { "%.0f mAh".format(it / 1000.0) } ?: "Not set",
            designSource
        ), LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(5) })
        capacityRow.addView(metric(
            "Full-charge capacity",
            fullCapacity?.let { "%.0f mAh".format(it / 1000.0) } ?: "Unavailable",
            fullSource
        ), LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(5) })
        content.addView(capacityRow, margin())

        content.addView(title("Hardware diagnostics"))
        val hardwareRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        hardwareRow.addView(metric(
            "Cycle count",
            hardwareCycleCount?.toString() ?: "Unavailable",
            diagnostics.cycleCount.source?.name?.replace('_', ' ') ?: diagnostics.cycleCount.status.name.replace('_', ' ')
        ), LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(5) })
        hardwareRow.addView(metric(
            "System health flag",
            if (s.health == "Good") "No fault reported" else s.health,
            "Android status only; not State of Health"
        ), LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(5) })
        content.addView(hardwareRow, margin())

        val dataCard = card()
        dataCard.addView(txt("READING SOURCES", 10f, 0xFF94A3B8.toInt(), true))
        dataCard.addView(txt(
            "Design capacity: " + diagnostics.designCapacityUah.status.name.replace('_', ' ') +
                " • Full-charge capacity: " + diagnostics.fullChargeCapacityUah.status.name.replace('_', ' ') +
                " • Cycle count: " + diagnostics.cycleCount.status.name.replace('_', ' '),
            11f, 0xFFE2E8F0.toInt()
        ))
        dataCard.addView(txt(
            "Unavailable values are not guessed. OEM-only readings will appear only after an authorized Itel/Transsion interface and required permission are available.",
            10f, 0xFF94A3B8.toInt()
        ))
        content.addView(dataCard, margin())

        manualCapacityMeasurementPanel(s)
    }
    private fun manualCapacityMeasurementPanel(s:BatterySnapshot) {
        content.addView(title("Manual battery health measurement"))
        content.addView(txt("Step 1: Enter the battery's rated/design capacity in mAh (from its official specification). This is not the measured capacity.",11f,0xFF94A3B8.toInt()))
        val capacityInput=EditText(this).apply {
            hint="Rated capacity in mAh"
            inputType=android.text.InputType.TYPE_CLASS_NUMBER
            setSingleLine(true)
            setText(prefs.getLong("manual_design_capacity_mah",0L).takeIf{it>0L}?.toString() ?: "")
            setTextColor(0xFFFFFFFF.toInt())
            setHintTextColor(0xFF64748B.toInt())
            setPadding(dp(14),dp(10),dp(14),dp(10))
            background=android.graphics.drawable.GradientDrawable().apply{setColor(0xFF141923.toInt());cornerRadius=dp(12).toFloat();setStroke(dp(1),0xFF273244.toInt())}
        }
        content.addView(capacityInput,margin())
        content.addView(action("Save rated capacity"){
            val value=capacityInput.text.toString().trim().toLongOrNull()
            if(value==null || value !in 100L..30000L) Toast.makeText(this,"Enter a valid rated capacity (100–30000 mAh).",Toast.LENGTH_LONG).show()
            else {prefs.edit().putLong("manual_design_capacity_mah",value).apply();Toast.makeText(this,"Rated capacity saved.",Toast.LENGTH_SHORT).show();render(BatterySnapshot.read(this))}
        },margin())
        content.addView(txt("Step 2: Start the discharge measurement while unplugged. Keep the phone in normal use; VoltPulse records battery percentage and charge-counter readings. Do not force a deep discharge.",11f,0xFF94A3B8.toInt()))
        val active=prefs.getBoolean("capacity_test_active",false)
        val start=prefs.getLong("capacity_test_start",0L)
        val end=prefs.getLong("capacity_test_end",0L)
        val samples=if(start>0L)store.samplesSince(start) else emptyList()
        val valid=samples.filter{it.status=="Discharging" && it.source=="Battery" && it.chargeCounterUah!=null && it.chargeCounterUah>0}
        val span=if(valid.isNotEmpty()) valid.maxOf{it.level}-valid.minOf{it.level} else 0
        if(active) {
            val elapsed=((System.currentTimeMillis()-start)/60000L).coerceAtLeast(0L)
            content.addView(metric("Manual measurement","RUNNING • $elapsed minutes","Current battery: ${s.level?.let{"$it%"} ?: "Unavailable"} • Valid samples: ${valid.size} • Discharge span: $span%"),margin())
            content.addView(action("Finish & calculate battery health"){
                val snapshot=BatterySnapshot.read(this);val now=System.currentTimeMillis()
                store.addSample(snapshot,now)
                prefs.edit().putBoolean("capacity_test_active",false).putLong("capacity_test_end",now).apply()
                val result=BatteryHealthDiagnostics.estimateFullChargeCapacity(store.samplesSince(start),start,now)
                Toast.makeText(this,if(result!=null) "Measurement calculated from ${result.sampleCount} samples." else "Measurement saved, but reliable data is insufficient. Check the requirements below.",Toast.LENGTH_LONG).show()
                render(snapshot)
            },margin())
            content.addView(action("Cancel measurement"){
                prefs.edit().putBoolean("capacity_test_active",false).putLong("capacity_test_start",0L).putLong("capacity_test_end",0L).apply()
                render(BatterySnapshot.read(this))
            },margin())
        } else {
            content.addView(metric("Last manual measurement",if(end>start) "Completed" else "Not started",if(end>start) "Review the measured FCC above; start a new run to replace it." else "Requires unplugged discharging and readable charge-counter data."),margin())
            content.addView(action("Start manual measurement"){
                val now=BatterySnapshot.read(this)
                if(now.status!="Discharging" || now.source!="Battery") Toast.makeText(this,"Unplug the charger and wait for Discharging status.",Toast.LENGTH_LONG).show()
                else if(now.level==null || now.chargeCounterUah==null || now.chargeCounterUah<=0) Toast.makeText(this,"This phone is not exposing a usable charge-counter reading; this discharge method cannot calculate capacity on this device.",Toast.LENGTH_LONG).show()
                else {
                    val time=System.currentTimeMillis();store.addSample(now,time)
                    prefs.edit().putLong("capacity_test_start",time).putLong("capacity_test_end",0L).putBoolean("capacity_test_active",true).apply()
                    Toast.makeText(this,"Manual measurement started. Continue normal unplugged use and collect at least 8 distinct samples across 30% discharge and 30 minutes.",Toast.LENGTH_LONG).show()
                    render(now)
                }
            },margin())
        }
        content.addView(metric("Measurement acceptance criteria","8+ distinct SOC samples • 30%+ discharge • 30+ minutes","Requires real charge-counter readings and a consistent discharge trend. No estimate is produced when checks fail."),margin())
        content.addView(txt("Health % is calculated only when both rated/design capacity and measured full-charge capacity are available. If this device does not expose charge-counter data, the app will say so instead of inventing a result. The estimate is not a laboratory measurement.",10f,0xFF94A3B8.toInt()))
    }
    private fun history() {
        content.addView(title("Battery history"))

        // Keep backup and restore actions at the top so they are immediately discoverable.
        val backupCard = card()
        backupCard.addView(title("Backup & restore"))
        backupCard.addView(txt(
            "Move your battery history between installs. Import adds records and skips exact duplicates; it never erases existing history.",
            11f, 0xFF94A3B8.toInt()
        ))
        val backupActions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        backupActions.addView(Button(this).apply {
            text = "Import CSV"
            isAllCaps = false
            textSize = 13f
            setTextColor(0xFFFFFFFF.toInt())
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(0xFF0D9488.toInt())
                cornerRadius = dp(12).toFloat()
            }
            setPadding(dp(8), dp(10), dp(8), dp(10))
            setOnClickListener { importCsv() }
        }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { rightMargin = dp(8) })
        backupActions.addView(Button(this).apply {
            text = "Export CSV"
            isAllCaps = false
            textSize = 13f
            setTextColor(0xFFFFFFFF.toInt())
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(0xFF334155.toInt())
                cornerRadius = dp(12).toFloat()
            }
            setPadding(dp(8), dp(10), dp(8), dp(10))
            setOnClickListener { exportCsv() }
        }, LinearLayout.LayoutParams(0, dp(48), 1f))
        backupCard.addView(backupActions, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(10)
        })
        content.addView(backupCard, margin())

        val points = store.samples(24)
        content.addView(title("Last 24 hours"))
        content.addView(card().apply {
            addView(HistoryChart(this@MainActivity).apply { this.points = points },
                LinearLayout.LayoutParams(-1, dp(220)))
        }, margin())
        content.addView(metric("Recorded samples", points.size.toString(),
            "Collected while app is open or background monitoring is enabled"), margin())
        val temperatures = points.mapNotNull { it.temperatureC }
        val voltages = points.mapNotNull { it.voltageMv }
        content.addView(metric("Temperature range",
            if (temperatures.isEmpty()) "Unavailable" else "${"%.1f".format(temperatures.minOrNull())}–${"%.1f".format(temperatures.maxOrNull())} °C",
            "Recorded battery sensor readings"), margin())
        content.addView(metric("Voltage range",
            if (voltages.isEmpty()) "Unavailable" else "${"%.3f".format(voltages.minOrNull()!! / 1000.0)}–${"%.3f".format(voltages.maxOrNull()!! / 1000.0)} V",
            "Recorded battery voltage"), margin())

        content.addView(title("Screen-on / screen-off discharge"))
        val screen = PowerSessionMetrics.screenDrain(points)
        content.addView(metric("Screen-on drain",
            screen.screenOnPercentPerHour?.let { "%.1f%% per hour".format(it) } ?: "Insufficient data",
            "${screen.screenOnSamples} valid discharging samples; requires 10+ minutes and measurable drain"), margin())
        content.addView(metric("Screen-off drain",
            screen.screenOffPercentPerHour?.let { "%.1f%% per hour".format(it) } ?: "Insufficient data",
            "${screen.screenOffSamples} valid discharging samples; requires 10+ minutes and measurable drain"), margin())

        content.addView(title("Charging & discharging sessions"))
        val sessions = store.sessions()
        if (sessions.isEmpty()) content.addView(txt(
            "No complete power sessions recorded yet. Keep VoltPulse open or enable background monitoring.",
            12f, 0xFF94A3B8.toInt()
        ))
        sessions.take(20).forEach { session ->
            val end = session.end ?: System.currentTimeMillis()
            val pointsForSession = store.samplesBetween(session.start, end)
            val m = PowerSessionMetrics.measure(session, pointsForSession)
            val duration = formatDuration(m.durationMs)
            val endLabel = session.end?.let { DateFormat.getDateTimeInstance().format(Date(it)) } ?: "In progress"
            val levelText = session.endLevel?.let { "${session.startLevel}% → ${it}%" } ?: "${session.startLevel}% → ongoing"
            val rateLabel = if (session.type == "Charging") "Average charge rate" else "Average discharge rate"
            val rate = m.ratePercentPerHour?.let { "%.1f%%/hour".format(kotlin.math.abs(it)) } ?: "Insufficient data"
            val mah = m.rateMahPerHour?.let { " • %.0f mAh/hour".format(it) } ?: ""
            val temp = m.averageTemperatureC?.let { " • avg %.1f °C".format(it) } ?: ""
            content.addView(metric("${session.type} • $duration", levelText,
                "$endLabel • $rateLabel: $rate$mah$temp • ${m.sampleCount} samples"), margin())
        }
        content.addView(txt(
            "Rates use recorded device readings, not charger labels. Gaps, small level changes or missing charge-counter data are reported as insufficient.",
            10f, 0xFF64748B.toInt()
        ))
        content.addView(txt("Up to 30 days of local samples are retained.", 10f, 0xFF64748B.toInt()))
    }
    private fun tests(s:BatterySnapshot) {
        content.addView(title("Battery observation test"))
        content.addView(txt("Measures real battery level and temperature. No artificial CPU/GPU stress is run.",12f,0xFF94A3B8.toInt()))
        val choices=LinearLayout(this).apply{
            orientation=LinearLayout.HORIZONTAL
            setPadding(dp(5),dp(5),dp(5),dp(5))
            background=android.graphics.drawable.GradientDrawable().apply{
                setColor(0xFF0B0E14.toInt());cornerRadius=dp(14).toFloat()
                setStroke(dp(1),0xFF273244.toInt())
            }
        }
        listOf(5,15,30).forEach{m->
            val selected=testMinutes==m
            val option=TextView(this).apply{
                text="$m min";textSize=13f;gravity=Gravity.CENTER
                setPadding(dp(8),dp(12),dp(8),dp(12))
                setTextColor(if(selected)0xFF34D399.toInt() else 0xFFCBD5E1.toInt())
                background=android.graphics.drawable.GradientDrawable().apply{
                    cornerRadius=dp(10).toFloat()
                    setColor(if(selected)0xFF123329.toInt() else 0x00000000)
                    if(selected)setStroke(dp(1),0xFF10B981.toInt())
                }
                alpha=if(testing)0.45f else 1f
                isEnabled=!testing
                setOnClickListener{testMinutes=m;render(s)}
            }
            choices.addView(option,LinearLayout.LayoutParams(0,-2,1f).apply{marginEnd=dp(4)})
        }
        content.addView(choices,margin());content.addView(metric("Duration","$testMinutes minutes","Screen-on observation"),margin())
        if(testing){
            val sec=((testEnd-System.currentTimeMillis())/1000).coerceAtLeast(0)
            content.addView(metric("Observation running",(sec/60).toString()+"m "+(sec%60)+"s remaining","Started "+DateFormat.getTimeInstance().format(Date(testStart))),margin())
            content.addView(action("Stop observation test"){stopTest();render(BatterySnapshot.read(this))})
        }else content.addView(action("Start observation test"){
            val now=BatterySnapshot.read(this);testStart=System.currentTimeMillis();testEnd=testStart+testMinutes*60000L
            testStartLevel=now.level;testing=true;render(now)
        })
        content.addView(metric("Current battery",s.level?.let{"$it%"} ?: "Unavailable","Actual device reading"),margin())
        if(!testing && testStart>0L){
            val end=s.level
            val drain=if(testStartLevel!=null && end!=null)(testStartLevel!!-end).toString()+" percentage points" else "Unavailable"
            content.addView(metric("Last observation result",drain,"Observation complete or stopped"),margin())
        }

        content.addView(title("Full-charge capacity measurement"))
        val capacityStart=prefs.getLong("capacity_test_start",0L)
        val capacityActive=prefs.getBoolean("capacity_test_active",false)
        val hardware=BatteryHealthDiagnostics.readHardwareMetrics()
        if(capacityActive){
            val elapsed=((System.currentTimeMillis()-capacityStart)/60000L).coerceAtLeast(0)
            content.addView(metric("Capacity test","Running • $elapsed minutes","Keep charger unplugged; use the phone normally while it discharges"),margin())
            content.addView(action("Finish & evaluate capacity test"){
                val endSnapshot=BatterySnapshot.read(this)
                val endTime=System.currentTimeMillis()
                store.addSample(endSnapshot,endTime)
                prefs.edit().putBoolean("capacity_test_active",false).putLong("capacity_test_end",endTime).apply()
                val result=BatteryHealthDiagnostics.estimateFullChargeCapacity(store.samplesSince(capacityStart),capacityStart,endTime)
                Toast.makeText(this,if(result!=null) "Capacity estimate ready" else "Test saved, but data is insufficient. Start a new test and collect more discharge samples.",Toast.LENGTH_LONG).show()
                render(endSnapshot)
            })
        }else{
            content.addView(action("Start / restart capacity measurement"){
                val startSnapshot=BatterySnapshot.read(this)
                if(startSnapshot.status!="Discharging" || startSnapshot.source!="Battery"){
                    Toast.makeText(this,"Unplug the charger and wait until the battery is discharging before starting.",Toast.LENGTH_LONG).show()
                    return@action
                }
                if(startSnapshot.chargeCounterUah==null || startSnapshot.chargeCounterUah<=0){
                    Toast.makeText(this,"This device is not exposing a usable charge-counter reading. Discharge estimation may not be possible.",Toast.LENGTH_LONG).show()
                    return@action
                }
                val startTime=System.currentTimeMillis()
                store.addSample(startSnapshot,startTime)
                prefs.edit().putLong("capacity_test_start",startTime).putLong("capacity_test_end",0L).putBoolean("capacity_test_active",true).apply()
                Toast.makeText(this,"Capacity test started. Keep the charger unplugged and collect at least 30% discharge over 30 minutes.",Toast.LENGTH_LONG).show()
                render(startSnapshot)
            })
        }
        val savedStart=prefs.getLong("capacity_test_start",0L)
        val savedEnd=prefs.getLong("capacity_test_end",0L)
        if(savedStart>0L && savedEnd>savedStart && !capacityActive){
            val result=BatteryHealthDiagnostics.estimateFullChargeCapacity(store.samplesSince(savedStart),savedStart,savedEnd)
            content.addView(metric("Estimated full-charge capacity",result?.let{"%.0f mAh".format(it.fullChargeCapacityUah/1000.0)} ?: "Insufficient reliable data",
                result?.let{"Estimate from ${it.sampleCount} samples across ${it.socSpanPercent}% battery range"} ?: "Needs 8+ distinct valid samples, 30%+ discharge and at least 30 minutes with charge-counter data"),margin())
        }else{
            content.addView(metric("Capacity test requirements","30%+ discharge • 8+ distinct samples • 30+ minutes","Charge-counter readings must be available while unplugged and discharging"),margin())
        }
        content.addView(metric("Device BMS full-charge capacity",hardware.fullChargeCapacityUah?.let{"%.0f mAh".format(it/1000.0)} ?: "Unavailable","Direct hardware value, if Android permits access"),margin())
        content.addView(txt("For reliable sampling, keep Background monitoring enabled if the phone will be locked. Otherwise keep VoltPulse open. Do not deliberately overheat or fully drain the battery.",10f,0xFF94A3B8.toInt()))
    }
    private fun stopTest(){testing=false;prefs.edit().putLong("last_test_start",testStart).putInt("last_test_start_level",testStartLevel ?: -1).putLong("last_test_end",System.currentTimeMillis()).apply()}
    private fun settings() {
        content.addView(title("Alerts & preferences"))
        toggle("Enable notifications","alerts_enabled",true)
        backgroundMonitoringToggle()
        toggle("Charge target alert","charge_alarm",true)
        toggle("Low battery alert","low_alarm",true);toggle("Overheating alert","heat_alarm",true)
        threshold("Charge alert at","charge_target",80,50,100,"%")
        threshold("Low battery alert at","low_target",20,5,40,"%")
        threshold("Temperature alert at","heat_target",45,38,60,"°C")
        chargingAnimationSettings()
        content.addView(txt("Background monitoring uses an ongoing notification and samples every 30 seconds. Android or the device manufacturer may still restrict background execution.",10f,0xFF94A3B8.toInt()))
        content.addView(title("About"));content.addView(metric("Version",BuildConfig.VERSION_NAME,"Native Kotlin • Android 8.0+"),margin())
        content.addView(metric("Privacy","Local storage only","No account or cloud upload"),margin())
    }

    private fun chargingAnimationSettings() {
        content.addView(title("Charging experience"))
        content.addView(txt("Choose the look that appears in your charging display. Your selection is saved on this phone.", 12f, 0xFF94A3B8.toInt()))
        val styles = ChargingAnimationStyle.values()
        var selected = ChargingAnimationStyle.fromName(prefs.getString("charging_animation_style", null))

        val selectedCard = card().apply {
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(0xFF101D25.toInt())
                cornerRadius = dp(24).toFloat()
                setStroke(dp(1), 0xFF10B981.toInt())
            }
        }
        selectedCard.addView(txt("LIVE PREVIEW", 10f, 0xFF34D399.toInt(), true))
        val preview = ChargingAnimationView(this, selected).apply {
            level = BatterySnapshot.read(this@MainActivity).level ?: 50
        }
        selectedCard.addView(preview, LinearLayout.LayoutParams(-1, dp(184)))
        selectedCard.addView(txt(selected.title, 18f, 0xFFFFFFFF.toInt(), true))
        selectedCard.addView(txt(selected.description, 11f, 0xFF94A3B8.toInt()))
        selectedCard.addView(action("Open full-screen preview") {
            startActivity(Intent(this, ChargingAnimationActivity::class.java).putExtra("preview_mode", true))
        })
        content.addView(selectedCard, margin())

        content.addView(title("Animation styles"))
        val rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        styles.toList().chunked(2).forEach { pair ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            pair.forEach { style ->
                val tile = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(10), dp(10), dp(10), dp(10))
                    background = android.graphics.drawable.GradientDrawable().apply {
                        cornerRadius = dp(18).toFloat()
                        setColor(if (style == selected) 0xFF123329.toInt() else 0xFF141923.toInt())
                        setStroke(dp(if (style == selected) 2 else 1), if (style == selected) 0xFF10B981.toInt() else 0xFF273244.toInt())
                    }
                    isClickable = true
                    isFocusable = true
                }
                val thumb = ChargingAnimationView(this, style).apply {
                    level = BatterySnapshot.read(this@MainActivity).level ?: 50
                }
                tile.addView(thumb, LinearLayout.LayoutParams(-1, dp(104)))
                tile.addView(txt(style.title, 13f, 0xFFFFFFFF.toInt(), true))
                tile.addView(txt(style.description, 10f, 0xFF94A3B8.toInt()))
                tile.setOnClickListener {
                    prefs.edit().putString("charging_animation_style", style.name).apply()
                    renderState(uiState)
                }
                row.addView(tile, LinearLayout.LayoutParams(0, -2, 1f).apply {
                    if (row.childCount == 0) rightMargin = dp(6) else leftMargin = dp(6)
                    bottomMargin = dp(10)
                })
            }
            if (pair.size == 1) row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
            rows.addView(row)
        }
        content.addView(rows)
        content.addView(title("When charger is connected"))
        toggle("Enable VoltPulse charging display", "charging_animation_enabled", true)
        val overlayCard = card()
        overlayCard.addView(txt("LOCK-SCREEN DISPLAY", 10f, 0xFF34D399.toInt(), true))
        overlayCard.addView(txt("Allow VoltPulse to show your selected animation over the lock screen when a charger is connected.", 12f, 0xFFCBD5E1.toInt()))
        val overlayAllowed = Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(this)
        overlayCard.addView(txt(if (overlayAllowed) "Overlay permission: Allowed" else "Overlay permission: Not granted", 12f, if (overlayAllowed) 0xFF34D399.toInt() else 0xFFFBBF24.toInt(), true))
        val overlaySwitchRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        overlaySwitchRow.addView(txt("Show animation over lock screen", 13f, 0xFFFFFFFF.toInt()), LinearLayout.LayoutParams(0, -2, 1f))
        overlaySwitchRow.addView(Switch(this@MainActivity).apply {
            isChecked = prefs.getBoolean("charging_overlay_enabled", true) && overlayAllowed
            setOnCheckedChangeListener { _, enabled ->
                if (enabled && Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(this@MainActivity)) {
                    isChecked = false
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                } else {
                    prefs.edit().putBoolean("charging_overlay_enabled", enabled).apply()
                }
            }
        })
        overlayCard.addView(overlaySwitchRow)
        overlayCard.addView(action(if (overlayAllowed) "Overlay permission settings" else "Enable lock-screen display") {
            if (Build.VERSION.SDK_INT >= 23) {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            }
        })
        content.addView(overlayCard, margin())
        content.addView(txt("The lock-screen animation uses Android's user-approved overlay permission. It does not replace Itel's protected system charging animation; if the device firmware hides overlays on its keyguard, Android/device policy may still prevent it.", 10f, 0xFF94A3B8.toInt()))
    }

    private fun backgroundMonitoringToggle(){
        val row=card().apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL}
        row.addView(txt("Background monitoring",14f,0xFFFFFFFF.toInt()),LinearLayout.LayoutParams(0,-2,1f))
        row.addView(Switch(this).apply{
            isChecked=prefs.getBoolean("background_monitoring",false)
            setOnCheckedChangeListener{_,enabled->
                prefs.edit().putBoolean("background_monitoring",enabled).apply()
                val service=Intent(this@MainActivity,BatteryMonitorService::class.java)
                if(enabled){
                    try{
                        if(Build.VERSION.SDK_INT>=26)startForegroundService(service) else startService(service)
                        Toast.makeText(this@MainActivity,"Background monitoring enabled",Toast.LENGTH_SHORT).show()
                    }catch(e:Exception){
                        prefs.edit().putBoolean("background_monitoring",false).apply()
                        isChecked=false
                        Toast.makeText(this@MainActivity,"Could not start monitoring: "+(e.message ?: "service error"),Toast.LENGTH_LONG).show()
                    }
                }else{
                    stopService(service)
                    Toast.makeText(this@MainActivity,"Background monitoring stopped",Toast.LENGTH_SHORT).show()
                }
            }
        })
        content.addView(row,margin())
    }
    private fun toggle(label:String,key:String,default:Boolean){
        val row=card().apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL}
        row.addView(txt(label,14f,0xFFFFFFFF.toInt()),LinearLayout.LayoutParams(0,-2,1f))
        row.addView(Switch(this).apply{isChecked=prefs.getBoolean(key,default);setOnCheckedChangeListener{_,v->prefs.edit().putBoolean(key,v).apply()}})
        content.addView(row,margin())
    }
    private fun threshold(label:String,key:String,default:Int,min:Int,max:Int,suffix:String){
        val box=card();val value=txt(label+": "+prefs.getInt(key,default)+suffix,13f,0xFFFFFFFF.toInt(),true);box.addView(value)
        box.addView(SeekBar(this).apply{this.max=max-min;progress=(prefs.getInt(key,default)-min).coerceIn(0,this.max)
            setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{
                override fun onProgressChanged(seekBar:SeekBar?,p:Int,fromUser:Boolean){val v=min+p;value.text=label+": "+v+suffix;if(fromUser)prefs.edit().putInt(key,v).apply()}
                override fun onStartTrackingTouch(seekBar:SeekBar?){}
                override fun onStopTrackingTouch(seekBar:SeekBar?){}
            })})
        content.addView(box,margin())
    }
    private fun exportCsv(){
        val i=Intent(Intent.ACTION_CREATE_DOCUMENT).apply{addCategory(Intent.CATEGORY_OPENABLE);type="text/csv";putExtra(Intent.EXTRA_TITLE,"VoltPulse-history.csv")}
        startActivityForResult(i,702)
    }
    private fun importCsv(){
        val i=Intent(Intent.ACTION_OPEN_DOCUMENT).apply{addCategory(Intent.CATEGORY_OPENABLE);type="text/*";addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)}
        startActivityForResult(i,703)
    }
    private fun readCsv(uri:Uri):String {
        val bytes=contentResolver.openInputStream(uri)?.use { input ->
            val output=ByteArrayOutputStream()
            val buffer=ByteArray(8192)
            var total=0
            while(true){
                val count=input.read(buffer)
                if(count<0)break
                total+=count
                require(total<=20*1024*1024){"CSV file is larger than the 20 MB import limit."}
                output.write(buffer,0,count)
            }
            output.toByteArray()
        } ?: error("Could not open the selected CSV file.")
        return String(bytes,Charsets.UTF_8)
    }
    @Deprecated("Legacy result API supports minSdk 26")
    override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?){
        super.onActivityResult(requestCode,resultCode,data)
        if(resultCode!=RESULT_OK)return
        val uri:Uri=data?.data ?: return
        if(requestCode==702){
            try{
                val output=contentResolver.openOutputStream(uri) ?: error("Could not create the selected file.")
                output.bufferedWriter().use{it.write(store.exportCsv())}
                Toast.makeText(this,"CSV export saved",Toast.LENGTH_SHORT).show()
            }catch(e:Exception){Toast.makeText(this,"Export failed: ${e.message}",Toast.LENGTH_LONG).show()}
        }else if(requestCode==703){
            try{
                val csv=readCsv(uri)
                val preview=HistoryCsvCodec.parse(csv)
                android.app.AlertDialog.Builder(this)
                    .setTitle("Import VoltPulse history?")
                    .setMessage("Found ${preview.samples.size} battery samples and ${preview.sessions.size} power sessions.\n\nImport will add these records. Exact duplicates will be skipped. Existing history will not be deleted.")
                    .setNegativeButton("Cancel",null)
                    .setPositiveButton("Import"){_,_->
                        try{
                            val result=store.importCsv(csv)
                            Toast.makeText(this,"Imported ${result.importedSamples} samples and ${result.importedSessions} sessions; skipped ${result.skippedDuplicates} duplicates.",Toast.LENGTH_LONG).show()
                            if(uiState.selectedTab=="History")render(BatterySnapshot.read(this))
                        }catch(e:Exception){Toast.makeText(this,"Import failed: ${e.message}",Toast.LENGTH_LONG).show()}
                    }.show()
            }catch(e:Exception){Toast.makeText(this,"Import rejected: ${e.message}",Toast.LENGTH_LONG).show()}
        }
    }
    private fun metric(name:String,value:String,hint:String):LinearLayout{
        val box=card().apply{setPadding(dp(13),dp(11),dp(13),dp(11))}
        box.addView(txt(name,11f,0xFF94A3B8.toInt()));box.addView(txt(value,18f,0xFFFFFFFF.toInt(),true));box.addView(txt(hint,9f,0xFF64748B.toInt()));return box
    }
    private fun title(s:String)=txt(s,18f,0xFFFFFFFF.toInt(),true).apply{setPadding(dp(2),dp(12),dp(2),dp(12))}
    private fun card()=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(14),dp(14),dp(14),dp(14));background=android.graphics.drawable.GradientDrawable().apply{setColor(0xFF141923.toInt());cornerRadius=dp(20).toFloat();setStroke(dp(1),0xFF273244.toInt())}}
    private fun txt(s:String,size:Float,color:Int,bold:Boolean=false)=TextView(this).apply{text=s;textSize=size;setTextColor(color);if(bold)typeface=android.graphics.Typeface.DEFAULT_BOLD;setPadding(0,dp(3),0,dp(3))}
    private fun action(s:String,run:()->Unit)=Button(this).apply{
        text=s
        isAllCaps=false
        textSize=14f
        typeface=android.graphics.Typeface.DEFAULT_BOLD
        setTextColor(0xFFF8FAFC.toInt())
        minHeight=dp(54)
        minimumHeight=dp(54)
        setPadding(dp(18),dp(12),dp(18),dp(12))
        val secondary=s.contains("cancel",ignoreCase=true)
        background=android.graphics.drawable.GradientDrawable().apply{
            cornerRadius=dp(16).toFloat()
            if(secondary){
                setColor(0xFF1B2431.toInt())
                setStroke(dp(1),0xFF334155.toInt())
            }else{
                setColor(0xFF0D9F75.toInt())
                setStroke(dp(1),0xFF34D399.toInt())
            }
        }
        elevation=dp(2).toFloat()
        setOnClickListener{run()}
    }
    private fun margin()=LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(10)}
    private fun dp(v:Int)=(v*resources.displayMetrics.density).toInt()
}
private class Gauge(context:android.content.Context):View(context){
    var value:Int?=null
        set(v){field=v?.coerceIn(0,100);invalidate()}
    private val track=Paint(3).apply{color=0xFF263244.toInt();style=Paint.Style.STROKE;strokeWidth=12f;strokeCap=Paint.Cap.ROUND}
    private val progress=Paint(3).apply{color=0xFF10B981.toInt();style=Paint.Style.STROKE;strokeWidth=12f;strokeCap=Paint.Cap.ROUND}
    private val text=Paint(3).apply{color=-1;textSize=43f;textAlign=Paint.Align.CENTER;typeface=android.graphics.Typeface.DEFAULT_BOLD}
    override fun onDraw(canvas:Canvas){super.onDraw(canvas);val p=16f;val rect=RectF(p,p,width-p,height-p);canvas.drawArc(rect,-90f,360f,false,track);value?.let{canvas.drawArc(rect,-90f,360f*it/100f,false,progress)};canvas.drawText(value?.let{"$it%"} ?: "--",width/2f,height/2f+15f,text)}
}
