package com.example.voiceassistant.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneNumberValidatorTest {

    @Test
    fun `normalize strips spaces dashes and parentheses while keeping leading plus`() {
        assertEquals("+919876543210", PhoneNumberValidator.normalize("+91 (987) 654-3210"))
        assertEquals("9876543210", PhoneNumberValidator.normalize("98765 43210"))
    }

    @Test
    fun `isValid accepts 10 digit and E164 numbers and rejects invalid ones`() {
        assertTrue(PhoneNumberValidator.isValid("9876543210"))
        assertTrue(PhoneNumberValidator.isValid("+919876543210"))
        assertFalse(PhoneNumberValidator.isValid("12345"))
        assertFalse(PhoneNumberValidator.isValid("abc"))
        assertFalse(PhoneNumberValidator.isValid(""))
    }

    @Test
    fun `extractPhoneNumber finds valid numbers in spoken text`() {
        assertEquals("9876543210", PhoneNumberValidator.extractPhoneNumber("9876543210"))
        assertEquals("+919876543210", PhoneNumberValidator.extractPhoneNumber("+91 98765 43210"))
        assertNull(PhoneNumberValidator.extractPhoneNumber("123"))
    }
}
