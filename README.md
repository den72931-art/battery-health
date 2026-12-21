# VoltPulse
Native Kotlin Android battery diagnostics app (Android 8.0+).

## Implemented
- Live battery level, status, source, voltage, temperature, chemistry, current and calculated power where exposed by hardware.
- Battery health diagnostics distinguish the Android health-state flag from a measured health percentage. Design capacity, BMS full-charge capacity and hardware cycle count are shown only when readable from device telemetry.
- Guided manual battery-health measurement lets the user enter the battery's rated design capacity and estimate full-charge capacity from real discharge/charge-counter samples; it requires at least eight distinct SOC samples, a 30-percentage-point discharge and a 30-minute window; it never substitutes a remaining-charge counter for full-charge capacity.
- Local SQLite history, 24-hour chart, charging and discharging session durations, measured percentage-per-hour and charge-counter mAh-per-hour rates, temperature summaries and CSV export and import with validation, transactional writes, and exact-duplicate skipping.
- Screen-on versus screen-off discharge-rate comparison, based on recorded screen state and real discharging samples.
- Configurable charge-target, low-battery and overheating notifications.
- 5/15/30-minute screen-on battery observation test (not a synthetic CPU/GPU benchmark).
- Optional foreground-service background monitoring with an ongoing notification and 30-second sampling.
- Trend-based charging speed, configurable charge-target ETA, discharge rate, and estimated remaining time when enough recent samples exist. Session averages are calculated from recorded sample windows; mAh/hour is omitted when charge-counter readings are missing or inconsistent.
- Charging/discharging session rates require at least five minutes of usable samples, a measurable level change, and no large sampling gap. Screen-on/off comparisons require at least ten minutes of valid samples per state. Missing data is labelled insufficient rather than guessed.
- Local preferences and device-only storage.
- Provider-based diagnostics architecture with per-metric provenance, explicit unsupported/permission/error states, and an OEM integration contract for future authorized Itel/Transsion SDK or system-service access. See [OEM diagnostics architecture](docs/OEM_DIAGNOSTICS_ARCHITECTURE.md).
- Initial MVVM foundation: lifecycle-aware `BatteryViewModel`, immutable `BatteryUiState`, and StateFlow-driven Activity rendering. See [UI/MVVM migration notes](docs/UI_MVVM_MIGRATION.md).

## Installing app updates without uninstalling
- The Android application ID is permanently `com.voltpulse.app`; do not change it for normal updates.
- Every update must increase `versionCode` and keep the same signing key. The current app version is `0.8.3` (versionCode 13).
- GitHub Actions requires the four `VOLTPULSE_*` repository Actions secrets and fails rather than creating an APK with a temporary key.
- Create one long-lived Android upload keystore and store its Base64 contents as `VOLTPULSE_KEYSTORE_BASE64`, plus `VOLTPULSE_KEYSTORE_PASSWORD`, `VOLTPULSE_KEY_ALIAS`, and `VOLTPULSE_KEY_PASSWORD` in GitHub repository Actions secrets. Never commit or share the keystore or passwords.
- Keep the keystore backed up securely. Losing it prevents signing compatible updates to installations signed with that key.
- Android installs a compatible signed APK over the existing app. The app's SQLite database and preferences remain in place during a normal package update; do not uninstall to update.

## History backup and restore
- In **History**, use **Export history as CSV** to save a backup and **Import history from CSV** to restore it after reinstalling.
- Import is additive: existing records are not deleted. Exact matching samples and sessions are skipped to prevent duplicate restores.
- The importer validates the complete file before writing and commits the restore in one SQLite transaction. Files larger than 20 MB are rejected.
- Current exports preserve session end timestamps. Older VoltPulse CSV exports remain importable, but their format did not contain session end timestamps, so those older session records restore without an end time.
- Keep the CSV backup in a location outside the app's private storage before uninstalling or clearing app data.


## Charging animation gallery
- Settings includes eight selectable charging animation styles: Classic Glow, Futuristic Ring, Battery Fill, Bubble Style, Liquid Flow, Energy Ring, Minimal Circle, and Cute Mascot.
- Settings renders eight animated style tiles and a live preview in the same tab; selecting a tile refreshes the in-tab preview. A separate full-screen preview is also available. The selection is stored locally.
- When enabled, connecting a charger starts a foreground service and displays the selected animation in a full-screen `TYPE_APPLICATION_OVERLAY` window after the user grants Android's **Display over other apps** permission in Settings. The screen wakes briefly; tapping the overlay closes it. Disconnecting power removes the overlay and stops the service.
- If overlay permission is not granted, or the device blocks overlay display on its keyguard, VoltPulse falls back to a user-tappable charging notification. The overlay is an app window, not a protected system/keyguard window, and it does not replace Itel's original system charging animation.
- Overlay visibility on the lock screen must be verified on the target device/firmware; Android and OEM keyguard policy can hide application overlays.

## Background monitoring
Enable **Settings → Background monitoring** to keep sampling after leaving the app. Android displays an ongoing notification while the service is active. The service can still be stopped by system or manufacturer battery-management policies; continuous operation is not guaranteed on every device. Disable the setting to stop it.

The foreground service uses Android's `specialUse` foreground-service type for user-enabled battery diagnostics. Distribution through Google Play may require the applicable foreground-service declaration and review.

## Charging and drain estimates
Charging speed and drain rate are calculated from recorded battery percentage changes over a recent window. Estimates require at least five minutes and a measurable percentage change; otherwise the app displays that more data is needed. These are rough trend estimates, not charger wattage or guaranteed remaining time. Screen brightness, network, workload, temperature, and battery-gauge rounding can change the result.

## Battery capacity measurement
- Start **Health → Manual battery health measurement**, unplug the phone and use it normally while it discharges. Do not intentionally overheat or force a deep discharge.
- Keep background monitoring enabled while the phone is locked, or keep VoltPulse open so samples continue.
- The estimate requires readable charge-counter data, at least eight distinct state-of-charge samples, and at least a 30 percentage-point state-of-charge span and a 30-minute observation window. If requirements are not met, the app reports insufficient data.
- A test estimate is labelled as an estimate and is not a BMS reading. Capacity health percentage is shown only when design capacity and full-charge capacity are both available. No Good/Excellent badge is inferred from Android health state.

## Measurement limitations
Android and device vendors do not expose every battery metric consistently. Unsupported design capacity, full-charge capacity, cycle count, and other unavailable values are shown as unavailable rather than estimated or fabricated. Background operation must be tested on each device, including screen-off and battery-optimization behavior.
