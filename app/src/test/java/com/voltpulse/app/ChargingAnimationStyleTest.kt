package com.voltpulse.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class ChargingAnimationStyleTest {
    @Test fun exposesAllEightAnimationStyles() {
        assertEquals(8, ChargingAnimationStyle.values().size)
    }

    @Test fun everyStyleHasDisplayText() {
        ChargingAnimationStyle.values().forEach {
            assertNotNull(it.title.takeIf(String::isNotBlank))
            assertNotNull(it.description.takeIf(String::isNotBlank))
        }
    }

    @Test fun unknownPreferenceFallsBackToFuturisticRing() {
        assertEquals(ChargingAnimationStyle.FUTURISTIC_RING, ChargingAnimationStyle.fromName("unknown"))
    }

    @Test fun deduplicatesConnectEventsWithinTwoSeconds() {
        assertEquals(true, ChargingAnimationDispatcher.shouldDispatchConnect(10_000L, 0L))
        assertEquals(false, ChargingAnimationDispatcher.shouldDispatchConnect(11_500L, 10_000L))
        assertEquals(true, ChargingAnimationDispatcher.shouldDispatchConnect(12_000L, 10_000L))
    }

    @Test fun detectsOnlyRealPlugTransitions() {
        assertEquals(null, ChargingAnimationDispatcher.detectPlugTransition(null, true))
        assertEquals(null, ChargingAnimationDispatcher.detectPlugTransition(null, false))
        assertEquals(null, ChargingAnimationDispatcher.detectPlugTransition(true, true))
        assertEquals(null, ChargingAnimationDispatcher.detectPlugTransition(false, false))
        assertEquals(
            android.content.Intent.ACTION_POWER_CONNECTED,
            ChargingAnimationDispatcher.detectPlugTransition(false, true)
        )
        assertEquals(
            android.content.Intent.ACTION_POWER_DISCONNECTED,
            ChargingAnimationDispatcher.detectPlugTransition(true, false)
        )
    }

    @Test fun startsOverlayImmediatelyForShowAndPreviewActions() {
        assertEquals(true, ChargingAnimationDispatcher.shouldStartOverlayImmediately(ChargingOverlayService.ACTION_SHOW))
        assertEquals(true, ChargingAnimationDispatcher.shouldStartOverlayImmediately(ChargingOverlayService.ACTION_PREVIEW))
        assertEquals(false, ChargingAnimationDispatcher.shouldStartOverlayImmediately(ChargingOverlayService.ACTION_STOP))
        assertEquals(false, ChargingAnimationDispatcher.shouldStartOverlayImmediately(null))
    }

    @Test fun reappearsOnScreenWakeOnlyWhenChargingLockedEnabledAndNotDismissed() {
        assertEquals(true, ChargingAnimationDispatcher.shouldShowOnScreenWake(isCharging = true, isLocked = true, enabled = true, dismissedForWake = false))
        assertEquals(false, ChargingAnimationDispatcher.shouldShowOnScreenWake(isCharging = true, isLocked = true, enabled = true, dismissedForWake = true))
        assertEquals(false, ChargingAnimationDispatcher.shouldShowOnScreenWake(isCharging = true, isLocked = false, enabled = true, dismissedForWake = false))
        assertEquals(false, ChargingAnimationDispatcher.shouldShowOnScreenWake(isCharging = false, isLocked = true, enabled = true, dismissedForWake = false))
        assertEquals(false, ChargingAnimationDispatcher.shouldShowOnScreenWake(isCharging = true, isLocked = true, enabled = false, dismissedForWake = false))
    }

    @Test fun expiresDismissedForWakeAfterTtlOrWhenUnset() {
        val ttl = ChargingAnimationDispatcher.DISMISS_TTL_MS
        assertEquals(true, ChargingAnimationDispatcher.isDismissedForWakeExpired(nowMs = 10_000L, dismissedAtMs = 0L, ttlMs = ttl))
        assertEquals(false, ChargingAnimationDispatcher.isDismissedForWakeExpired(nowMs = 100_000L, dismissedAtMs = 50_000L, ttlMs = ttl))
        assertEquals(false, ChargingAnimationDispatcher.isDismissedForWakeExpired(nowMs = 50_000L + ttl - 1L, dismissedAtMs = 50_000L, ttlMs = ttl))
        assertEquals(true, ChargingAnimationDispatcher.isDismissedForWakeExpired(nowMs = 50_000L + ttl, dismissedAtMs = 50_000L, ttlMs = ttl))
    }

    @Test fun keepsServiceInStandbyOnlyWhenEnabledAndPluggedOrOptedIn() {
        assertEquals(false, ChargingAnimationDispatcher.shouldStayInStandby(enabled = false, isPlugged = true, keepWatcherAlive = true))
        assertEquals(false, ChargingAnimationDispatcher.shouldStayInStandby(enabled = false, isPlugged = false, keepWatcherAlive = false))
        assertEquals(true, ChargingAnimationDispatcher.shouldStayInStandby(enabled = true, isPlugged = true, keepWatcherAlive = false))
        assertEquals(true, ChargingAnimationDispatcher.shouldStayInStandby(enabled = true, isPlugged = false, keepWatcherAlive = true))
        assertEquals(true, ChargingAnimationDispatcher.shouldStayInStandby(enabled = true, isPlugged = true, keepWatcherAlive = true))
        assertEquals(false, ChargingAnimationDispatcher.shouldStayInStandby(enabled = true, isPlugged = false, keepWatcherAlive = false))
    }
}
