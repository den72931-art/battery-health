# UI architecture and MVVM migration

## Phase 2, step 1: immutable UI state

The Activity remains the Android view/controller boundary. The initial MVVM
foundation moves display state out of the Activity into a lifecycle-aware
AndroidX ViewModel.

- `BatteryUiState` is immutable and contains the latest battery snapshot,
  selected tab, and temperature display unit.
- `BatteryUiAction` describes user/system events.
- `BatteryUiState.reduce` is a pure state transition function.
- `BatteryViewModel` owns a StateFlow and applies actions.
- `MainActivity` observes state only while STARTED and renders the latest
  state. Configuration changes retain the ViewModel state.

## Deliberately not migrated yet

The following are intentionally left in their existing owners during this
first incremental step: SQLite `HistoryStore`, SharedPreferences settings,
foreground/background monitoring, alert notifications, CSV export, manual
capacity-test workflow, and individual screen rendering. They will move only
in later steps after their contracts and regression tests are in place.

## Compatibility

- Application ID remains `com.voltpulse.app`.
- Minimum SDK remains Android 8.0 / API 26.
- Existing preference keys and SQLite schema are unchanged.
- Existing tabs and UI layout are retained.
- No Compose migration or full UI rewrite is part of this step.
