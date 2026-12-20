package com.voltpulse.app.ui

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Lifecycle-aware presentation state holder. Activity owns rendering while
 * this ViewModel owns the state that must survive configuration changes.
 */
class BatteryViewModel : ViewModel() {
    private val mutableUiState = MutableStateFlow(BatteryUiState())
    val uiState: StateFlow<BatteryUiState> = mutableUiState.asStateFlow()

    fun dispatch(action: BatteryUiAction) {
        mutableUiState.value = mutableUiState.value.reduce(action)
    }

    fun updateSnapshot(snapshot: com.voltpulse.app.BatterySnapshot) =
        dispatch(BatteryUiAction.SnapshotUpdated(snapshot))

    fun selectTab(tab: String) = dispatch(BatteryUiAction.TabSelected(tab))

    fun toggleTemperatureUnit() = dispatch(BatteryUiAction.TemperatureUnitToggled)
}
