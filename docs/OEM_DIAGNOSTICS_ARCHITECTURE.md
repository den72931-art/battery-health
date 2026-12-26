# VoltPulse diagnostics architecture

## Goals

VoltPulse keeps its Android 8.0+ baseline while allowing an authorized OEM
provider to contribute deeper battery telemetry later. The architecture is
provider-based so OEM-specific code does not need to be mixed into the UI,
history database, or measurement algorithms.

## Layers

1. **Presentation** — Dashboard, Health, History, Tests, and Settings. UI code
   displays values and their provenance; it does not probe hardware interfaces.
2. **Diagnostics repository** — merges metrics from providers independently.
   A missing OEM metric does not hide an Android fallback, and a provider error
   is represented explicitly.
3. **Provider contract** — `BatteryDiagnosticsProvider` exposes a stable
   snapshot contract. Providers declare identity, priority, applicability,
   and read behavior.
4. **Platform providers** — `AndroidBatteryDiagnosticsProvider` adapts the
   current Android BatteryManager/broadcast and existing read-only kernel-node
   diagnostics.
5. **OEM provider (future)** — a separate implementation can be added only
   after Itel/Transsion supplies or approves a documented SDK, system service,
   or firmware interface.

## Data contract

Every metric carries:
- value and unit;
- status: AVAILABLE, NOT_EXPOSED, PERMISSION_REQUIRED, or ERROR;
- source: Android framework, OEM SDK, OEM system service, kernel interface,
  manual input, or software estimate;
- observation timestamp;
- optional explanatory detail.

Unavailable values have no numeric value. The repository never synthesizes a
missing hardware reading. Estimates remain separate from direct BMS/OEM values.

## Provider precedence

Providers are sorted by descending priority. The repository resolves each
metric independently:
1. use the first AVAILABLE value;
2. otherwise preserve PERMISSION_REQUIRED;
3. otherwise preserve ERROR;
4. otherwise report NOT_EXPOSED.

An OEM provider should use a higher priority than the Android fallback, but an
OEM permission failure must not suppress a valid Android reading.

## Itel/Transsion integration contract

When official access is granted, implement a provider in a dedicated package
or module (for example, `diagnostics/itel`) that:
- uses only the SDK/API or service documented and approved by Itel/Transsion;
- checks device/model and SDK compatibility before querying;
- checks permission/authorization state explicitly;
- reports units, timestamps, status, and documented accuracy/resolution;
- catches service disconnection and version mismatch as explicit errors;
- never maps an estimate to an OEM/BMS source;
- does not request unrelated permissions or expose private user data.

The OEM provider can then be registered before
`AndroidBatteryDiagnosticsProvider` in
`BatteryDiagnosticsRepository.createDefault()`.

## Security and release requirements

- Keep application ID `com.voltpulse.app` stable.
- Keep the approved upload signing key stable for update compatibility.
- Never commit keystores, passwords, tokens, or OEM confidential SDK binaries.
- Store OEM credentials only in the approved secure build/release environment.
- Request least-privilege permissions and document each permission's purpose.
- Do not use hidden APIs, undocumented Binder services, SELinux bypasses, or
  writable sysfs nodes.
- Do not label Android's health flag as measured State of Health.
- Do not display a numeric capacity/health value when the underlying reading
  is unavailable or the estimate's quality checks fail.

## Validation gates

Before enabling an OEM provider in a production build:
1. verify written OEM authorization and SDK/API version;
2. validate provider compatibility on the approved Itel test device;
3. compare FCC/design capacity/cycle count against OEM service diagnostics;
4. test unavailable, denied, disconnected, malformed, and stale responses;
5. verify source labels and unit conversions;
6. run unit tests, Android CI, signing-certificate verification, and APK artifact
   checks;
7. complete on-device regression tests for history, alerts, background sampling,
   manual measurement, and battery data display.
