package com.voltpulse.app.diagnostics

import android.content.Context

/**
 * Combines provider readings per metric. A missing OEM value never erases a
 * valid Android fallback, and a missing Android value never becomes a guess.
 */
class BatteryDiagnosticsRepository(
    context: Context,
    providers: List<BatteryDiagnosticsProvider>
) {
    private val appContext = context.applicationContext
    private val orderedProviders = providers.sortedByDescending { it.priority }

    fun read(): BatteryDiagnosticsSnapshot {
        val snapshots = orderedProviders.mapNotNull { provider ->
            val supported = try {
                provider.isSupported(appContext)
            } catch (error: Throwable) {
                return@mapNotNull BatteryDiagnosticsSnapshot.failed(provider.providerId, error)
            }

            if (!supported) {
                null
            } else {
                try {
                    provider.read(appContext)
                } catch (error: Throwable) {
                    BatteryDiagnosticsSnapshot.failed(provider.providerId, error)
                }
            }
        }

        if (snapshots.isEmpty()) {
            return BatteryDiagnosticsSnapshot.unavailable("No diagnostic provider is available.")
        }

        fun <T : Any> select(field: (BatteryDiagnosticsSnapshot) -> DiagnosticMetric<T>) =
            DiagnosticMetricResolver.resolve(snapshots.map(field))

        return BatteryDiagnosticsSnapshot(
            batteryLevelPercent = select { it.batteryLevelPercent },
            chargingState = select { it.chargingState },
            powerSource = select { it.powerSource },
            voltageMv = select { it.voltageMv },
            currentNowUa = select { it.currentNowUa },
            chargeCounterUah = select { it.chargeCounterUah },
            temperatureCelsius = select { it.temperatureCelsius },
            chemistry = select { it.chemistry },
            androidHealthFlag = select { it.androidHealthFlag },
            designCapacityUah = select { it.designCapacityUah },
            fullChargeCapacityUah = select { it.fullChargeCapacityUah },
            cycleCount = select { it.cycleCount }
        )
    }

    companion object {
        /** Add an OEM provider here only after official access is granted. */
        fun createDefault(context: Context): BatteryDiagnosticsRepository =
            BatteryDiagnosticsRepository(
                context,
                listOf(AndroidBatteryDiagnosticsProvider())
            )
    }
}
