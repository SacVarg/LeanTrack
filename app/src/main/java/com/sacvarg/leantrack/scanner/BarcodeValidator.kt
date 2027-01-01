package com.sacvarg.leantrack.scanner

/** Barcode helpers for the scanner: format validation and lookup candidates (UPC-A ↔ EAN-13). */
object BarcodeValidator {
    /** Strips whitespace and keeps digits. */
    fun clean(raw: String): String = raw.filter { it.isDigit() }

    /** GS1 check-digit validation for EAN-8, UPC-A, EAN-13 and GTIN-14. */
    fun isValidChecksum(raw: String): Boolean {
        val digits = clean(raw)
        if (digits.length !in setOf(8, 12, 13, 14)) return false
        var sum = 0
        var weight = 3
        for (i in digits.length - 2 downTo 0) {
            sum += (digits[i] - '0') * weight
            weight = if (weight == 3) 1 else 3
        }
        val check = (10 - (sum % 10)) % 10
        return check == digits.last() - '0'
    }

    /**
     * Codes to try when looking a scanned barcode up in the bundled database and Open Food Facts:
     * the code itself, the 13-digit zero-padded form and the 12-digit UPC-A form.
     */
    fun candidates(raw: String): List<String> {
        val digits = clean(raw)
        if (digits.isEmpty() || digits.length !in 8..14) return emptyList()
        val out = linkedSetOf(digits)
        if (digits.length == 12) out += "0$digits"
        if (digits.length == 13 && digits.startsWith("0")) out += digits.drop(1)
        if (digits.length == 14) {
            out += digits
            if (digits.startsWith("0")) out += digits.drop(1)
        }
        return out.toList()
    }

    fun isSupported(raw: String): Boolean {
        val digits = clean(raw)
        return digits.length in setOf(8, 12, 13, 14)
    }
}
