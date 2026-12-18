package com.voltpulse.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BatteryHealthDiagnosticsTest {
    private fun samples(span: Int = 50): List<CapacitySample> {
        val levels = listOf(30, 35, 40, 45, 50, 55, 60).filter { it <= 30 + span }
        return levels.mapIndexed { index, level ->
            CapacitySample(
                time = 1_000_000L + index * 10L * 60L * 1000L,
                level = level,
                chargeCounterUah = level * 40_000,
                status = "Discharging",
                source = "Battery"
            )
        }
    }

    @Test fun estimatesCapacityFromValidDischargeSamples() {
        val result = BatteryHealthDiagnostics.estimateFullChargeCapacity(samples())
        assertEquals(4_000_000L, result?.fullChargeCapacityUah)
        assertEquals(30, result?.socSpanPercent)
        assertEquals(7, result?.sampleCount)
    }

    @Test fun rejectsInsufficientSocSpan() {
        assertNull(BatteryHealthDiagnostics.estimateFullChargeCapacity(samples(20)))
    }

    @Test fun rejectsMissingChargeCounter() {
        val invalid = samples().map { it.copy(chargeCounterUah = null) }
        assertNull(BatteryHealthDiagnostics.estimateFullChargeCapacity(invalid))
    }

    @Test fun rejectsChargingSamples() {
        val invalid = samples().map { it.copy(status = "Charging", source = "USB") }
        assertNull(BatteryHealthDiagnostics.estimateFullChargeCapacity(invalid))
    }

    @Test fun rejectsTooShortTestWindow() {
        val invalid = samples().map { it.copy(time = 1_000_000L + (it.time % 7) * 1000L) }
        assertNull(BatteryHealthDiagnostics.estimateFullChargeCapacity(invalid))
    }

    @Test fun capacityEstimateUsesOnlySamplesInsideCompletedTestWindow() {
        val inside = samples().map { it.copy(time = it.time + 5_000_000L) }
        val outside = listOf(
            CapacitySample(1L, 10, 100_000, "Discharging", "Battery"),
            CapacitySample(20_000_000L, 95, 8_000_000, "Discharging", "Battery")
        )
        val result = BatteryHealthDiagnostics.estimateFullChargeCapacity(
            outside + inside,
            inside.first().time,
            inside.last().time
        )
        assertEquals(4_000_000L, result?.fullChargeCapacityUah)
        assertEquals(7, result?.sampleCount)
    }

    @Test fun rejectsInvalidCapacityTestWindow() {
        assertNull(BatteryHealthDiagnostics.estimateFullChargeCapacity(samples(), 100L, 100L))
        assertNull(BatteryHealthDiagnostics.estimateFullChargeCapacity(samples(), 200L, 100L))
    }

    @Test fun healthPercentRequiresBothCapacities() {
        assertNull(BatteryHealthDiagnostics.healthPercent(null, 4_000_000L))
        assertNull(BatteryHealthDiagnostics.healthPercent(4_000_000L, null))
        assertEquals(90, BatteryHealthDiagnostics.healthPercent(4_000_000L, 3_600_000L))
    }

    @Test fun rejectsHealthRatioAboveDesignCapacity() {
        assertNull(BatteryHealthDiagnostics.healthPercent(4_000_000L, 4_100_000L))
    }
}
