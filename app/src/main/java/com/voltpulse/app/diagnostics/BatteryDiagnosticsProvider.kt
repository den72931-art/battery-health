package com.voltpulse.app.diagnostics

import android.content.Context

/**
 * One source of battery telemetry.
 *
 * Future Itel/Transsion integrations should implement this interface using
 * the official SDK, documented Binder service, or OEM-approved firmware API.
 * Do not probe undocumented services or bypass Android permission boundaries.
 */
interface BatteryDiagnosticsProvider {
    val providerId: String
    val priority: Int
    fun isSupported(context: Context): Boolean
    fun read(context: Context): BatteryDiagnosticsSnapshot
}

data class BatteryDiagnosticsSnapshot(
    val batteryLevelPercent: DiagnosticMetric<Int>,
    val chargingState: DiagnosticMetric<String>,
    val powerSource: DiagnosticMetric<String>,
    val voltageMv: DiagnosticMetric<Int>,
    val currentNowUa: DiagnosticMetric<Int>,
    val chargeCounterUah: DiagnosticMetric<Int>,
    val temperatureCelsius: DiagnosticMetric<Double>,
    val chemistry: DiagnosticMetric<String>,
    val androidHealthFlag: DiagnosticMetric<String>,
    val designCapacityUah: DiagnosticMetric<Long>,
    val fullChargeCapacityUah: DiagnosticMetric<Long>,
    val cycleCount: DiagnosticMetric<Int>
) {
    companion object {
        fun unavailable(detail: String? = null) = BatteryDiagnosticsSnapshot(
            batteryLevelPercent = DiagnosticMetric.unavailable("%", detail = detail),
            chargingState = DiagnosticMetric.unavailable("state", detail = detail),
            powerSource = DiagnosticMetric.unavailable("source", detail = detail),
            voltageMv = DiagnosticMetric.unavailable("mV", detail = detail),
            currentNowUa = DiagnosticMetric.unavailable("µA", detail = detail),
            chargeCounterUah = DiagnosticMetric.unavailable("µAh", detail = detail),
            temperatureCelsius = DiagnosticMetric.unavailable("°C", detail = detail),
            chemistry = DiagnosticMetric.unavailable("text", detail = detail),
            androidHealthFlag = DiagnosticMetric.unavailable("system flag", detail = detail),
            designCapacityUah = DiagnosticMetric.unavailable("µAh", detail = detail),
            fullChargeCapacityUah = DiagnosticMetric.unavailable("µAh", detail = detail),
            cycleCount = DiagnosticMetric.unavailable("cycles", detail = detail)
        )

        fun failed(providerId: String, error: Throwable) = BatteryDiagnosticsSnapshot(
            batteryLevelPercent = failure("%", providerId, error),
            chargingState = failure("state", providerId, error),
            powerSource = failure("source", providerId, error),
            voltageMv = failure("mV", providerId, error),
            currentNowUa = failure("µA", providerId, error),
            chargeCounterUah = failure("µAh", providerId, error),
            temperatureCelsius = failure("°C", providerId, error),
            chemistry = failure("text", providerId, error),
            androidHealthFlag = failure("system flag", providerId, error),
            designCapacityUah = failure("µAh", providerId, error),
            fullChargeCapacityUah = failure("µAh", providerId, error),
            cycleCount = failure("cycles", providerId, error)
        )

        private fun <T : Any> failure(unit: String, providerId: String, error: Throwable) =
            DiagnosticMetric.unavailable<T>(
                unit = unit,
                status = MetricStatus.ERROR,
                detail = "${providerId} failed (${error.javaClass.simpleName})."
            )
    }
}
