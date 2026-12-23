package com.example.grafana_native.renderer

import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

object ValueFormatter {
    fun format(value: Double, unit: String, decimals: Int?): String {
        val spec = when (unit) {
            "", "none", "decimal" -> ScaleSpec()
            "short" -> ScaleSpec(1_000.0, listOf("", "K", "M", "B", "T"))
            "bytes" -> ScaleSpec(1_024.0, listOf("B", "KiB", "MiB", "GiB", "TiB"))
            "bits" -> ScaleSpec(1_000.0, listOf("bit", "Kbit", "Mbit", "Gbit", "Tbit"))
            "Bps" -> ScaleSpec(1_024.0, listOf("B/s", "KiB/s", "MiB/s", "GiB/s", "TiB/s"))
            "pps" -> ScaleSpec(1_000.0, listOf("pps", "Kpps", "Mpps", "Gpps", "Tpps"))
            "Hz" -> ScaleSpec(1_000.0, listOf("Hz", "kHz", "MHz", "GHz", "THz"))
            "percentunit" -> ScaleSpec(multiplier = 100.0, suffix = "%")
            "percent" -> ScaleSpec(suffix = "%")
            "ms" -> ScaleSpec(suffix = "ms")
            "s" -> ScaleSpec(suffix = "s")
            "celsius" -> ScaleSpec(suffix = "°C")
            "fahrenheit" -> ScaleSpec(suffix = "°F")
            "currency", "currencyUSD" -> ScaleSpec(prefix = "$")
            "currencyCNY" -> ScaleSpec(prefix = "¥")
            else -> ScaleSpec(suffix = unit)
        }
        val scaled = scale(value * spec.multiplier, spec)
        val number = formatNumber(scaled.value, decimals)
        val suffix = spec.suffix.ifEmpty { scaled.suffix }
        return when {
            spec.prefix.isNotEmpty() && suffix.isNotEmpty() -> spec.prefix + number + " " + suffix
            spec.prefix.isNotEmpty() -> spec.prefix + number
            suffix.isNotEmpty() -> number + if (suffix in setOf("%", "°C", "°F")) suffix else " $suffix"
            else -> number
        }
    }

    private fun scale(value: Double, spec: ScaleSpec): ScaledValue {
        if (spec.factor == null) return ScaledValue(value, spec.suffix)
        var current = value
        var index = 0
        while (kotlin.math.abs(current) >= spec.factor && index < spec.suffixes.lastIndex) {
            current /= spec.factor
            index += 1
        }
        return ScaledValue(current, spec.suffixes[index])
    }

    private fun formatNumber(value: Double, decimals: Int?): String {
        val formatter = DecimalFormat("#,##0", DecimalFormatSymbols.getInstance(Locale.US))
        formatter.roundingMode = RoundingMode.HALF_UP
        formatter.maximumFractionDigits = (decimals ?: 2).coerceIn(0, 10)
        formatter.minimumFractionDigits = 0
        return formatter.format(value)
    }

    private data class ScaleSpec(
        val factor: Double? = null,
        val suffixes: List<String> = emptyList(),
        val multiplier: Double = 1.0,
        val prefix: String = "",
        val suffix: String = "",
    )

    private data class ScaledValue(val value: Double, val suffix: String)
}
