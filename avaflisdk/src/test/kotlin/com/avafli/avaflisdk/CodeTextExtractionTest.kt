package com.avafli.avaflisdk

import com.avafli.avaflisdk.ui.v2.AvafliV2CodeText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 3.4.0: the six-digit code pulled from clipboard text for "Paste code", and
 * the digits kept from a typed / pasted field value.
 */
class CodeTextExtractionTest {

    @Test
    fun plainSixDigitRun() {
        assertEquals("123456", AvafliV2CodeText.extractCode("Your code is 123456"))
        assertEquals("123456", AvafliV2CodeText.extractCode("123456"))
        assertEquals("123456", AvafliV2CodeText.extractCode("Code: 123456. It expires in 10 minutes."))
    }

    @Test
    fun spacedOrDashedGroupsCollapseToSix() {
        assertEquals("123456", AvafliV2CodeText.extractCode("Your code is 123 456"))
        assertEquals("123456", AvafliV2CodeText.extractCode("123-456"))
        assertEquals("123456", AvafliV2CodeText.extractCode("12 34 56"))
    }

    @Test
    fun firstCodeWinsWhenSeveral() {
        assertEquals("111111", AvafliV2CodeText.extractCode("111111 then 222222"))
    }

    @Test
    fun longerNumbersAndShortOnesAreNotCodes() {
        assertNull(AvafliV2CodeText.extractCode("Order 1234567"))
        assertNull(AvafliV2CodeText.extractCode("12345"))
        assertNull(AvafliV2CodeText.extractCode("Call 555 123 4567"))
    }

    @Test
    fun nothingUsable() {
        assertNull(AvafliV2CodeText.extractCode(null))
        assertNull(AvafliV2CodeText.extractCode(""))
        assertNull(AvafliV2CodeText.extractCode("   "))
        assertNull(AvafliV2CodeText.extractCode("See you tomorrow"))
    }

    @Test
    fun fieldInputKeepsDigitsOnlyUpToSix() {
        assertEquals("12", AvafliV2CodeText.digitsForField("12"))
        assertEquals("12", AvafliV2CodeText.digitsForField("1a2"))
        assertEquals("123456", AvafliV2CodeText.digitsForField("123 456"))
        assertEquals("123456", AvafliV2CodeText.digitsForField("Code: 123 456"))
        // Seven digits typed: the first six stay (the field caps at six).
        assertEquals("123456", AvafliV2CodeText.digitsForField("1234567"))
        assertEquals("", AvafliV2CodeText.digitsForField(""))
    }
}
