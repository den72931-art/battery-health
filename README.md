# VoltPulse
Native Kotlin Android battery diagnostics app (Android 8.0+).

## Implemented
- Live battery level, status, source, voltage, temperature, chemistry, current and calculated power where exposed by hardware.
- Honest health/capacity screen; unsupported capacity and cycle count are not fabricated.
- Local SQLite history, 24-hour chart, charging-session records and CSV export.
- Configurable charge-target, low-battery and overheating notifications.
- 5/15/30-minute screen-on battery observation test (not a synthetic CPU/GPU benchmark).
- Optional foreground-service background monitoring with an ongoing notification and 30-second sampling.
- Trend-based charging speed, configurable charge-target ETA, discharge rate, and estimated remaining time when enough recent samples exist.
- Local preferences and device-only storage.

## Installing app updates without uninstalling
- The Android application ID is permanently `com.voltpulse.app`; do not change it for normal updates.
- Every update must increase `versionCode` and keep the same signing key. The current app version is `0.4.1` (versionCode 5).
- GitHub Actions uses a stable signing key when the four `VOLTPULSE_*` repository Actions secrets are configured. Without them, CI falls back to the runner's temporary debug key; that APK is not guaranteed to update an APK from another run.
- Create one long-lived Android upload keystore and store its Base64 contents as `VOLTPULSE_KEYSTORE_BASE64`, plus `VOLTPULSE_KEYSTORE_PASSWORD`, `VOLTPULSE_KEY_ALIAS`, and `VOLTPULSE_KEY_PASSWORD` in GitHub repository Actions secrets. Never commit or share the keystore or passwords.
- Keep the keystore backed up securely. Losing it prevents signing compatible updates to installations signed with that key.
- Android installs a compatible signed APK over the existing app. The app's SQLite database and preferences remain in place during a normal package update; do not uninstall to update.

## Background monitoring
Enable **Settings → Background monitoring** to keep sampling after leaving the app. Android displays an ongoing notification while the service is active. The service can still be stopped by system or manufacturer battery-management policies; continuous operation is not guaranteed on every device. Disable the setting to stop it.

The foreground service uses Android's `specialUse` foreground-service type for user-enabled battery diagnostics. Distribution through Google Play may require the applicable foreground-service declaration and review.

## Charging and drain estimates
Charging speed and drain rate are calculated from recorded battery percentage changes over a recent window. Estimates require at least five minutes and a measurable percentage change; otherwise the app displays that more data is needed. These are rough trend estimates, not charger wattage or guaranteed remaining time. Screen brightness, network, workload, temperature, and battery-gauge rounding can change the result.

## Measurement limitations
Android and device vendors do not expose every battery metric consistently. Unsupported design capacity, full-charge capacity, cycle count, and other unavailable values are shown as unavailable rather than estimated or fabricated. Background operation must be tested on each device, including screen-off and battery-optimization behavior.
