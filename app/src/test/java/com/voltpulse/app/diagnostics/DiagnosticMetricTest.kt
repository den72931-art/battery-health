package com.voltpulse.app.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticMetricTest {
    @Test
    fun availableMetricRetainsValueAndProvenance() {
        val metric = DiagnosticMetric.available(
            value = 4_200_000L,
            unit = "µAh",
            source = MetricSource.OEM_SDK,
            observedAtEpochMs = 1234L
        )

        assertTrue(metric.isAvailable)
        assertEquals(4_200_000L, metric.value)
        assertEquals(MetricSource.OEM_SDK, metric.source)
        assertEquals(1234L, metric.observedAtEpochMs)
    }

    @Test
    fun availableFallbackWinsOverMissingHigherPriorityProvider() {
        val missingOem = DiagnosticMetric.unavailable<Long>(
            unit = "µAh",
            status = MetricStatus.PERMISSION_REQUIRED,
            source = MetricSource.OEM_SYSTEM_SERVICE,
            detail = "OEM approval required."
        )
        val androidValue = DiagnosticMetric.available(
            value = 4_000_000L,
            unit = "µAh",
            source = MetricSource.KERNEL_INTERFACE,
            observedAtEpochMs = 2000L
        )

        val resolved = DiagnosticMetricResolver.resolve(listOf(missingOem, androidValue))

        assertEquals(4_000_000L, resolved.value)
        assertEquals(MetricStatus.AVAILABLE, resolved.status)
        assertEquals(MetricSource.KERNEL_INTERFACE, resolved.source)
    }

    @Test
    fun permissionRequirementIsPreservedWhenNoProviderHasAValue() {
        val missingOem = DiagnosticMetric.unavailable<Int>(
            unit = "cycles",
            status = MetricStatus.PERMISSION_REQUIRED,
            source = MetricSource.OEM_SDK,
            detail = "OEM authorization required."
        )
        val missingAndroid = DiagnosticMetric.unavailable<Int>(unit = "cycles")

        val resolved = DiagnosticMetricResolver.resolve(listOf(missingOem, missingAndroid))

        assertEquals(MetricStatus.PERMISSION_REQUIRED, resolved.status)
        assertEquals("OEM authorization required.", resolved.detail)
        assertNull(resolved.value)
    }

    @Test
    fun unavailableMetricCannotClaimToContainAValue() {
        val metric = DiagnosticMetric.unavailable<Int>(unit = "mA")
        assertFalse(metric.isAvailable)
        assertNull(metric.value)
        assertEquals(MetricStatus.NOT_EXPOSED, metric.status)
    }
}
