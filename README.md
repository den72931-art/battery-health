# VoltPulse
Native Kotlin Android battery diagnostics app.

## Implemented
- Live battery level, status, source, voltage, temperature, chemistry, current and calculated power where exposed by hardware.
- Honest health/capacity screen; unsupported capacity and cycle count are not fabricated.
- Local SQLite history, 24-hour chart, charging-session records and CSV export.
- Configurable charge-target, low-battery and overheating notifications.
- 5/15/30-minute screen-on battery observation test (not a synthetic CPU/GPU benchmark).
- Local preferences and device-only storage.

History is sampled while the app is open. Background collection and persistent alerts need a later foreground-service phase and must respect Android background restrictions.
