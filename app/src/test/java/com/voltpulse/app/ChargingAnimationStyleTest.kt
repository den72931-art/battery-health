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
}
