package com.agroplan
import java.util.Locale

/** Pure spray math. null = an input is missing, so nothing is shown (never guessed). */
data class Dose(val total: Double?, val perTank: Double?, val bottles: Int?, val cost: Double?, val bottlesPerTank: Double?)

fun dose(area: Double, tank: Double, water: Double, rate: Double, per100L: Boolean, pack: Double, price: Double): Dose {
    val total = when {
        rate <= 0 || area <= 0 -> null
        per100L -> if (water > 0) rate * area * water / 100 else null
        else -> rate * area
    }
    val perTank = when {
        rate <= 0 || tank <= 0 -> null
        per100L -> rate * tank / 100
        else -> if (water > 0) rate * tank / water else null
    }
    val bottles = if (total != null && pack > 0) kotlin.math.ceil(total / pack - 1e-9).toInt() else null
    return Dose(total, perTank, bottles, if (bottles != null && price > 0) bottles * price else null,
        if (perTank != null && pack > 0) perTank / pack else null)
}

fun digits(s: String, ar: Boolean) = if (!ar) s else
    s.map { if (it in '0'..'9') '٠' + (it - '0') else if (it == '.') '٫' else it }.joinToString("")

fun fmt(x: Double?, ar: Boolean, decimals: Int = 1) =
    if (x == null) "—" else digits(String.format(Locale.US, "%.${decimals}f", x), ar)
