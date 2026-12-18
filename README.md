# VoltPulse

VoltPulse is a native Android battery monitoring and diagnostics app.

## Initial implementation
- Native Kotlin Android app (no WebView).
- Minimum Android version: 8.0 (API 26).
- OLED-inspired dark dashboard based on the supplied HTML reference.
- Live battery percentage, status, power source, voltage, temperature, technology, current and calculated battery-side power where supported.
- Unsupported hardware readings are shown as unavailable; prototype values are never presented as measurements.

## Build
The GitHub Actions workflow builds the debug APK using JDK 17 and Gradle 8.9.

## Accuracy notes
Android devices expose different subsets of battery telemetry. Design capacity, true full-charge capacity, cycle count, internal resistance and protocol-level charger identification are not universally available through public Android APIs. These must not be guessed.
