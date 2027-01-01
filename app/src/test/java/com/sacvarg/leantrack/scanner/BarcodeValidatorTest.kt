package com.sacvarg.leantrack.scanner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BarcodeValidatorTest {
    @Test
    fun `clean keeps digits only`() {
        assertEquals("8901234567890", BarcodeValidator.clean(" 890-1234 567890 "))
    }

    @Test
    fun `valid EAN-13 UPC-A EAN-8 and GTIN-14 checksums are accepted`() {
        // EAN-13 examples with known valid check digits
        assertTrue(BarcodeValidator.isValidChecksum("4006381333931"))
        assertTrue(BarcodeValidator.isValidChecksum("8901030865275"))
        // UPC-A
        assertTrue(BarcodeValidator.isValidChecksum("036000291452"))
        // EAN-8
        assertTrue(BarcodeValidator.isValidChecksum("96385074"))
    }

    @Test
    fun `wrong check digit or unsupported length is rejected`() {
        assertFalse(BarcodeValidator.isValidChecksum("4006381333932"))
        assertFalse(BarcodeValidator.isValidChecksum("8901030865278"))
        assertFalse(BarcodeValidator.isValidChecksum("12345"))
        assertFalse(BarcodeValidator.isValidChecksum(""))
        assertFalse(BarcodeValidator.isValidChecksum("123456789012345"))
    }

    @Test
    fun `candidates expand UPC-A and EAN-13 leading zero forms`() {
        assertEquals(listOf("036000291452", "0036000291452"), BarcodeValidator.candidates("036000291452"))
        assertEquals(listOf("0036000291452", "036000291452"), BarcodeValidator.candidates("0036000291452"))
        assertEquals(listOf("4006381333931"), BarcodeValidator.candidates("4006381333931"))
        assertEquals(listOf("96385074"), BarcodeValidator.candidates("96385074"))
        assertTrue(BarcodeValidator.candidates("123").isEmpty())
        assertTrue(BarcodeValidator.candidates("abc").isEmpty())
    }

    @Test
    fun `supported lengths`() {
        assertTrue(BarcodeValidator.isSupported("96385074"))
        assertTrue(BarcodeValidator.isSupported("036000291452"))
        assertTrue(BarcodeValidator.isSupported("4006381333931"))
        assertTrue(BarcodeValidator.isSupported("10036000291452"))
        assertFalse(BarcodeValidator.isSupported("123456789"))
    }
}
