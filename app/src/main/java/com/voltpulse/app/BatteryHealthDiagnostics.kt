package com.voltpulse.app

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import java.io.File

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
            names.forEach { name ->
                if (found.containsKey(name)) return@forEach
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

    fun estimateFullChargeCapacity(samples: List<CapacitySample>): CapacityEstimate? {
        val valid = samples.asSequence()
            .filter { it.status == "Discharging" && it.source == "Battery" }
            .filter { it.level in 1..100 && (it.chargeCounterUah ?: 0) > 0 }
            .distinctBy { it.level }
            .sortedBy { it.level }
            .toList()
        if (valid.size < 6) return null
        val low = valid.first()
        val high = valid.last()
        val span = high.level - low.level
        if (span < 30) return null
        if ((valid.maxOf { it.time } - valid.minOf { it.time }) < 30L * 60L * 1000L) return null

        // Fit charge-counter (uAh) against state-of-charge (%) to reduce single-sample noise.
        val meanX = valid.map { it.level.toDouble() }.average()
        val meanY = valid.map { it.chargeCounterUah!!.toDouble() }.average()
        var numerator = 0.0
        var denominator = 0.0
        valid.forEach {
            val dx = it.level - meanX
            numerator += dx * (it.chargeCounterUah!! - meanY)
            denominator += dx * dx
        }
        if (denominator <= 0.0) return null
        val capacity = numerator / denominator * 100.0
        val observedDelta = high.chargeCounterUah!!.toLong() - low.chargeCounterUah!!.toLong()
        if (observedDelta <= 0L || !capacity.isFinite()) return null
        if (capacity !in 100_000.0..30_000_000.0) return null
        return CapacityEstimate(capacity.toLong(), span, valid.size)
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
}
