package com.example.domain.model

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

object FixedPoint {
    const val SCALE: Long = 10_000L
    private val SCALE_BD = BigDecimal(SCALE)
    private val US_SYMBOLS = DecimalFormatSymbols(Locale.US)

    fun fromLong(whole: Long): Long = Math.multiplyExact(whole, SCALE)

    fun fromString(value: String?): Long {
        val cleaned = value?.trim().orEmpty()
        if (cleaned.isEmpty()) return 0L
        val normalized = normalizeDigitsToEnglish(cleaned)
        val bd = normalized.toBigDecimalOrNull() ?: return 0L
        return bd.multiply(SCALE_BD)
            .setScale(0, RoundingMode.HALF_UP)
            .longValueExact()
    }

    /** Line total = (aScaled * bScaled) / SCALE */
    fun multiply(aScaled: Long, bScaled: Long): Long {
        return BigDecimal(aScaled)
            .multiply(BigDecimal(bScaled))
            .divide(SCALE_BD, 0, RoundingMode.HALF_UP)
            .longValueExact()
    }

    /** Quotient = (numeratorScaled * SCALE) / denominatorScaled */
    fun divide(numeratorScaled: Long, denominatorScaled: Long): Long {
        require(denominatorScaled > 0L) { "لا يمكن القسمة على صفر" }
        return BigDecimal(numeratorScaled)
            .multiply(SCALE_BD)
            .divide(BigDecimal(denominatorScaled), 0, RoundingMode.HALF_UP)
            .longValueExact()
    }

    fun formatDisplay(scaled: Long, decimals: Int = 2): String {
        val bd = BigDecimal(scaled)
            .divide(SCALE_BD, decimals, RoundingMode.HALF_UP)
            .stripTrailingZeros()
        val pattern = if (decimals > 0) "#,##0.${"#".repeat(decimals)}" else "#,##0"
        val df = DecimalFormat(pattern, US_SYMBOLS)
        return df.format(bd)
    }

    fun formatPlain(scaled: Long, decimals: Int = 4): String {
        val bd = BigDecimal(scaled)
            .divide(SCALE_BD, decimals, RoundingMode.HALF_UP)
            .stripTrailingZeros()
        return if (bd.scale() <= 0) bd.toPlainString() else bd.toPlainString()
    }

    fun normalizeDigitsToEnglish(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when (ch) {
                in '٠'..'٩' -> sb.append(('0'.code + (ch.code - '٠'.code)).toChar())
                in '۰'..'۹' -> sb.append(('0'.code + (ch.code - '۰'.code)).toChar())
                '٫', ',' -> sb.append('.')
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }
}
