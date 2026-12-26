package com.voltpulse.app.ui

import com.voltpulse.app.BatterySnapshot

/**
 * Immutable presentation state. It contains display choices and the latest
 * snapshot; it does not own Android views, preferences, or database handles.
 */
data class BatteryUiState(
    val snapshot: BatterySnapshot? = null,
    val selectedTab: String = "Dashboard",
    val useFahrenheit: Boolean = false
) {
    companion object {
        val tabs = listOf("Dashboard", "Health", "History", "Tests", "Settings")
    }
}

sealed class BatteryUiAction {
    data class SnapshotUpdated(val snapshot: BatterySnapshot) : BatteryUiAction()
    data class TabSelected(val tab: String) : BatteryUiAction()
    object TemperatureUnitToggled : BatteryUiAction()
}

fun BatteryUiState.reduce(action: BatteryUiAction): BatteryUiState = when (action) {
    is BatteryUiAction.SnapshotUpdated -> copy(snapshot = action.snapshot)
    is BatteryUiAction.TabSelected ->
        if (action.tab in BatteryUiState.tabs) copy(selectedTab = action.tab) else this
    BatteryUiAction.TemperatureUnitToggled -> copy(useFahrenheit = !useFahrenheit)
}
