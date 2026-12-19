package com.voltpulse.app

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import java.io.File
import kotlin.math.sqrt

data class HardwareBatteryMetrics(
    val designCapacityUah: Long?,
    val fullChargeCapacityUah: Long?,
    val cycleCount: Int?,
    val readableNodes: List<String>
)

data class CapacitySample(
    val time: Long,
    val level: Int,
    val chargeCounterUah: Int?,
    val status: String?,
    val source: String?
)

data class CapacityEstimate(
    val fullChargeCapacityUah: Long,
    val socSpanPercent: Int,
    val sampleCount: Int
)

object BatteryHealthDiagnostics {
    private val roots = listOf("/sys/class/power_supply", "/sys/class/power_supply/battery")
    private val names = listOf("charge_full_design", "charge_full", "cycle_count")

    fun readHardwareMetrics(context: Context? = null): HardwareBatteryMetrics {
        val found = mutableMapOf<String, Long>()
        val readable = mutableListOf<String>()
        val dirs = linkedSetOf<File>()
        roots.forEach { root ->
            val file = File(root)
            if (file.isDirectory) {
                if (file.name == "battery") dirs.add(file)
                file.listFiles()?.filter { it.isDirectory }?.forEach { dirs.add(it) }
            }
        }
        dirs.forEach { dir ->
            names.forEach nameLoop@{ name ->
                if (found.containsKey(name)) return@nameLoop
                val node = File(dir, name)
                val value = runCatching { node.readText().trim().toLong() }.getOrNull()
                if (value != null && (value > 0L || (name == "cycle_count" && value >= 0L))) {
                    found[name] = value
                    readable += node.absolutePath
                }
            }
        }
        val broadcastCycleCount = context?.let { ctx ->
            runCatching {
                ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                    ?.getIntExtra(BatteryManager.EXTRA_CYCLE_COUNT, -1)
                    ?.takeIf { it >= 0 }
            }.getOrNull()
        }
        return HardwareBatteryMetrics(
            designCapacityUah = found["charge_full_design"],
            fullChargeCapacityUah = found["charge_full"],
            cycleCount = found["cycle_count"]?.takeIf { it <= Int.MAX_VALUE }?.toInt() ?: broadcastCycleCount,
            readableNodes = readable
        )
    }

    /**
     * Conservative discharge-only estimate. It deliberately returns null when the
     * device's charge-counter/SOC samples are sparse, contradictory, or non-linear.
     * Passing these checks is a data-quality gate, not a laboratory accuracy claim.
     */
    fun estimateFullChargeCapacity(samples: List<CapacitySample>): CapacityEstimate? {
        val valid = samples.asSequence()
            .filter { it.status == "Discharging" && it.source == "Battery" }
            .filter { it.time > 0L && it.level in 1..100 && (it.chargeCounterUah ?: 0) > 0 }
            .distinctBy { it.time }
            .sortedBy { it.time }
            .toList()

        if (valid.size < MIN_SAMPLE_COUNT) return null
        if (valid.last().time - valid.first().time < MIN_TEST_DURATION_MS) return null

        // During a discharge test, SOC must not materially rise. A one-point
        // gauge fluctuation is tolerated; larger reversals invalidate the run.
        if (valid.zipWithNext().any { (a, b) -> b.level > a.level + 1 }) return null

        val span = valid.maxOf { it.level } - valid.minOf { it.level }
        if (span < MIN_SOC_SPAN_PERCENT) return null

        // Collapse repeated SOC readings using the median counter value, so a
        // burst of samples at one percentage cannot dominate the fit.
        val points = valid.groupBy { it.level }.map { (level, group) ->
            level to median(group.map { it.chargeCounterUah!!.toDouble() })
        }.sortedBy { it.first }
        if (points.size < MIN_SAMPLE_COUNT) return null

        // Remaining charge must increase with SOC. Reject gauge jumps/recalibration
        // instead of turning them into a misleading capacity estimate.
        if (points.zipWithNext().any { (a, b) -> b.second < a.second * 0.97 }) return null

        val meanX = points.map { it.first.toDouble() }.average()
        val meanY = points.map { it.second }.average()
        var numerator = 0.0
        var denominator = 0.0
        points.forEach { (level, counter) ->
            val dx = level - meanX
            numerator += dx * (counter - meanY)
            denominator += dx * dx
        }
        if (denominator <= 0.0) return null
        val slope = numerator / denominator
        val capacity = slope * 100.0
        if (!capacity.isFinite() || capacity !in MIN_CAPACITY_UAH..MAX_CAPACITY_UAH) return null

        val intercept = meanY - slope * meanX
        val totalSquares = points.sumOf { (_, y) -> (y - meanY) * (y - meanY) }
        val residualSquares = points.sumOf { (x, y) ->
            val residual = y - (slope * x + intercept)
            residual * residual
        }
        if (totalSquares <= 0.0) return null
        val rSquared = 1.0 - residualSquares / totalSquares
        val rmse = sqrt(residualSquares / points.size)
        // Require a tight, near-linear relationship. This rejects poor fuel-gauge
        // counters and outlier-heavy runs rather than presenting false precision.
        if (rSquared < MIN_R_SQUARED || rmse > capacity * MAX_RELATIVE_RMSE) return null

        return CapacityEstimate(capacity.toLong(), span, points.size)
    }

    fun estimateFullChargeCapacity(samples: List<CapacitySample>, startTime: Long, endTime: Long): CapacityEstimate? {
        if (startTime <= 0L || endTime <= startTime) return null
        return estimateFullChargeCapacity(samples.filter { it.time in startTime..endTime })
    }

    fun healthPercent(designCapacityUah: Long?, fullChargeCapacityUah: Long?): Int? {
        if (designCapacityUah == null || fullChargeCapacityUah == null) return null
        if (designCapacityUah <= 0L || fullChargeCapacityUah <= 0L) return null
        return ((fullChargeCapacityUah.toDouble() / designCapacityUah) * 100.0)
            .takeIf { it in 1.0..100.0 }?.toInt()
    }

    private fun median(values: List<Double>): Double {
        val sorted = values.sorted()
        val middle = sorted.size / 2
        return if (sorted.size % 2 == 0) (sorted[middle - 1] + sorted[middle]) / 2.0 else sorted[middle]
    }

    private const val MIN_SAMPLE_COUNT = 8
    private const val MIN_SOC_SPAN_PERCENT = 30
    private const val MIN_TEST_DURATION_MS = 30L * 60L * 1000L
    private const val MIN_CAPACITY_UAH = 100_000.0
    private const val MAX_CAPACITY_UAH = 30_000_000.0
    private const val MIN_R_SQUARED = 0.98
    private const val MAX_RELATIVE_RMSE = 0.025
}
