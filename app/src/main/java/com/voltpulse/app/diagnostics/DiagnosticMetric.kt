package com.voltpulse.app.diagnostics

/**
 * Describes where a diagnostic value came from. OEM sources must only be used
 * through interfaces explicitly supplied or approved by the device manufacturer.
 */
enum class MetricSource {
    ANDROID_FRAMEWORK,
    OEM_SDK,
    OEM_SYSTEM_SERVICE,
    KERNEL_INTERFACE,
    MANUAL_INPUT,
    SOFTWARE_ESTIMATE
}

enum class MetricStatus {
    AVAILABLE,
    NOT_EXPOSED,
    PERMISSION_REQUIRED,
    ERROR
}

/**
 * A value plus its provenance and collection metadata.
 *
 * Unavailable values are represented explicitly; callers must never substitute
 * a guessed value for a missing hardware reading.
 */
data class DiagnosticMetric<T : Any>(
    val value: T?,
    val unit: String,
    val status: MetricStatus,
    val source: MetricSource? = null,
    val observedAtEpochMs: Long? = null,
    val detail: String? = null
) {
    init {
        require(unit.isNotBlank()) { "A metric unit/descriptor is required." }
        if (status == MetricStatus.AVAILABLE) {
            require(value != null) { "Available metrics must contain a value." }
            require(source != null) { "Available metrics must declare their source." }
            require(observedAtEpochMs != null && observedAtEpochMs > 0L) {
                "Available metrics must include a valid observation timestamp."
            }
        } else {
            require(value == null) { "Unavailable metrics must not contain a value." }
        }
    }

    val isAvailable: Boolean
        get() = status == MetricStatus.AVAILABLE

    companion object {
        fun <T : Any> available(
            value: T,
            unit: String,
            source: MetricSource,
            observedAtEpochMs: Long,
            detail: String? = null
        ) = DiagnosticMetric(value, unit, MetricStatus.AVAILABLE, source, observedAtEpochMs, detail)

        fun <T : Any> unavailable(
            unit: String,
            status: MetricStatus = MetricStatus.NOT_EXPOSED,
            source: MetricSource? = null,
            detail: String? = null
        ) = DiagnosticMetric<T>(null, unit, status, source, null, detail)
    }
}

/**
 * Selects the first usable value in provider-priority order. If none is
 * available, retain the most actionable failure instead of hiding it.
 */
object DiagnosticMetricResolver {
    fun <T : Any> resolve(candidates: List<DiagnosticMetric<T>>): DiagnosticMetric<T> {
        return candidates.firstOrNull { it.status == MetricStatus.AVAILABLE }
            ?: candidates.firstOrNull { it.status == MetricStatus.PERMISSION_REQUIRED }
            ?: candidates.firstOrNull { it.status == MetricStatus.ERROR }
            ?: candidates.firstOrNull()
            ?: DiagnosticMetric.unavailable("unknown")
    }
}
