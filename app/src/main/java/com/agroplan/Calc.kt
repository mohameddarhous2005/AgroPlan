package com.agroplan
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor

/** Pure spray math. null = an input is missing, so nothing is shown (never guessed). */
data class Dose(
    val total: Double?,
    val perTank: Double?,
    val bottles: Int?,
    val cost: Double?,
    val bottlesPerTank: Double?,
    val tanks: Double?,
    val lastTankDose: Double?
)

fun dose(
    area: Double,
    tank: Double,
    water: Double,
    rate: Double,
    basis: String, // "per100L", "per1L", "perFeddan"
    pack: Double,
    price: Double
): Dose {
    val total = when {
        rate <= 0 || area <= 0 -> null
        basis == "per100L" -> if (water > 0) rate * area * water / 100.0 else null
        basis == "per1L" -> if (water > 0) rate * area * water else null
        basis == "perFeddan" -> rate * area
        else -> null
    }
    val perTank = when {
        rate <= 0 || tank <= 0 -> null
        basis == "per100L" -> rate * tank / 100.0
        basis == "per1L" -> rate * tank
        basis == "perFeddan" -> if (water > 0) rate * tank / water else null
        else -> null
    }
    val tanks = if (area > 0 && water > 0 && tank > 0) (area * water) / tank else null
    val rem = if (tanks != null) tanks - floor(tanks) else 0.0
    val lastTankDose = if (perTank != null && rem > 0.01) perTank * rem else null
    val bottles = if (total != null && pack > 0) ceil(total / pack - 1e-9).toInt() else null
    return Dose(
        total = total,
        perTank = perTank,
        bottles = bottles,
        cost = if (bottles != null && price > 0) bottles * price else null,
        bottlesPerTank = if (perTank != null && pack > 0) perTank / pack else null,
        tanks = tanks,
        lastTankDose = lastTankDose
    )
}

fun batchText(tanks: Double?, ar: Boolean): String {
    if (tanks == null || tanks <= 0) return "\u2014"
    val full = floor(tanks).toInt()
    val rem = tanks - full
    val remLabel = when {
        rem < 0.05 -> ""
        rem in 0.40..0.60 -> if (ar) " + نص تحضيرة" else " + \u00bd batch"
        else -> if (ar) " + جزء من تحضيرة (${fmt(rem, true, 2)})" else " + partial batch (${fmt(rem, false, 2)})"
    }
    return when {
        full == 0 -> if (ar) "أقل من تحضيرة (${fmt(tanks, true, 2)})" else "Less than 1 batch (${fmt(tanks, false, 2)})"
        full == 1 -> (if (ar) "تحضيرة واحدة كاملة" else "1 full batch") + remLabel
        else -> (if (ar) "${digits(full.toString(), true)} تحضيرة كاملة" else "$full full batches") + remLabel
    }
}

fun digits(s: String, ar: Boolean) = if (!ar) s else
    s.map { if (it in '0'..'9') '\u0660' + (it - '0') else if (it == '.') '\u066b' else it }.joinToString("")

fun fmt(x: Double?, ar: Boolean, decimals: Int = 1) =
    if (x == null) "\u2014" else digits(String.format(Locale.US, "%.${decimals}f", x), ar)
