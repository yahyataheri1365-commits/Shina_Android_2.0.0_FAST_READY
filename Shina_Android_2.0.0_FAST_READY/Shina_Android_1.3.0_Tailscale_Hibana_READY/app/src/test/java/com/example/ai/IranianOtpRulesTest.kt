package com.example.ai

import org.junit.Assert.assertEquals
import org.junit.Test

class IranianOtpRulesTest {
    @Test
    fun normalizesLocalIranianMobile() {
        assertEquals("09123456789", IranianOtpRules.normalizePhone("09123456789"))
    }

    @Test
    fun normalizesInternationalIranianMobile() {
        assertEquals("09123456789", IranianOtpRules.normalizePhone("+989123456789"))
        assertEquals("09123456789", IranianOtpRules.normalizePhone("00989123456789"))
        assertEquals("09123456789", IranianOtpRules.normalizePhone("989123456789"))
        assertEquals("09123456789", IranianOtpRules.normalizePhone("9123456789"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNonIranianMobile() {
        IranianOtpRules.normalizePhone("+12025550123")
    }

    @Test
    fun normalizesPersianAndArabicOtpDigits() {
        assertEquals("123456", IranianOtpRules.normalizeOtpCode("۱۲۳۴۵۶"))
        assertEquals("123456", IranianOtpRules.normalizeOtpCode("١٢٣٤٥٦"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsOtpWithWrongLength() {
        IranianOtpRules.normalizeOtpCode("12345")
    }
}
