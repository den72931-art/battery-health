package com.voltpulse.app.diagnostics

import android.content.Context
import com.voltpulse.app.BatteryHealthDiagnostics
import com.voltpulse.app.BatterySnapshot

/**
 * Baseline provider backed by documented Android framework APIs plus the
 * app's existing read-only kernel-node diagnostics. No privileged access is assumed.
 */
class AndroidBatteryDiagnosticsProvider : BatteryDiagnosticsProvider {
    override val providerId: String = "android-framework"
    override val priority: Int = 10

    override fun isSupported(context: Context): Boolean = true

    override fun read(context: Context): BatteryDiagnosticsSnapshot {
        val observedAt = System.currentTimeMillis()
        val battery = BatterySnapshot.read(context)
        val hardware = BatteryHealthDiagnostics.readHardwareMetrics(context)

        fun <T : Any> metric(
            value: T?,
            unit: String,
            source: MetricSource = MetricSource.ANDROID_FRAMEWORK,
            detail: String? = null
        ): DiagnosticMetric<T> = if (value != null) {
            DiagnosticMetric.available(value, unit, source, observedAt, detail)
        } else {
            DiagnosticMetric.unavailable(unit, source = source, detail = detail ?: "Not exposed by this device.")
        }

        val cycleSource = if (hardware.readableNodes.any { it.endsWith("/cycle_count") }) {
            MetricSource.KERNEL_INTERFACE
        } else {
            MetricSource.ANDROID_FRAMEWORK
        }

        return BatteryDiagnosticsSnapshot(
            batteryLevelPercent = metric(battery.level, "%"),
            chargingState = metric(battery.status.takeUnless { it == "Unknown" || it == "Unavailable" }, "state"),
            powerSource = metric(battery.source.takeUnless { it == "Unavailable" }, "source"),
            voltageMv = metric(battery.voltageMv?.takeIf { it > 0 }, "mV"),
            currentNowUa = metric(battery.currentNowUa, "µA"),
            chargeCounterUah = metric(battery.chargeCounterUah?.takeIf { it > 0 }, "µAh"),
            temperatureCelsius = metric(battery.temperatureC, "°C"),
            chemistry = metric(battery.technology, "text"),
            androidHealthFlag = metric(battery.health.takeUnless { it == "Unavailable" }, "system flag"),
            designCapacityUah = metric(
                hardware.designCapacityUah?.takeIf { it > 0L },
                "µAh",
                MetricSource.KERNEL_INTERFACE
            ),
            fullChargeCapacityUah = metric(
                hardware.fullChargeCapacityUah?.takeIf { it > 0L },
                "µAh",
                MetricSource.KERNEL_INTERFACE
            ),
            cycleCount = metric(
                hardware.cycleCount?.takeIf { it >= 0 },
                "cycles",
                cycleSource
            )
        )
    }
}
