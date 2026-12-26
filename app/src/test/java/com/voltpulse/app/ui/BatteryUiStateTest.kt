package com.voltpulse.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BatteryUiStateTest {
    @Test
    fun selectsOnlyKnownTabs() {
        val initial = BatteryUiState()
        val selected = initial.reduce(BatteryUiAction.TabSelected("Health"))
        val invalid = selected.reduce(BatteryUiAction.TabSelected("Secret"))

        assertEquals("Health", selected.selectedTab)
        assertEquals("Health", invalid.selectedTab)
    }

    @Test
    fun togglesTemperatureUnitWithoutChangingSelectedTab() {
        val initial = BatteryUiState(selectedTab = "Dashboard")
        val fahrenheit = initial.reduce(BatteryUiAction.TemperatureUnitToggled)
        val celsius = fahrenheit.reduce(BatteryUiAction.TemperatureUnitToggled)

        assertTrue(fahrenheit.useFahrenheit)
        assertFalse(celsius.useFahrenheit)
        assertEquals("Dashboard", fahrenheit.selectedTab)
        assertEquals("Dashboard", celsius.selectedTab)
    }

    @Test
    fun defaultStateUsesDashboardAndCelsius() {
        val state = BatteryUiState()

        assertEquals("Dashboard", state.selectedTab)
        assertFalse(state.useFahrenheit)
    }
}
