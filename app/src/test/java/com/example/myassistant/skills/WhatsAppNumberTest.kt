package com.example.myassistant.skills

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WhatsAppNumberTest {
    @Test fun e164_fallback_formats_indian_local_numbers() {
        assertEquals("+919876543210", localNumberToE164("98765 43210", "IN"))
        assertEquals("+919876543210", localNumberToE164("098765-43210", "IN"))
        assertEquals("+919876543210", localNumberToE164("09876543210", "in"))
        assertEquals("+919876543210", localNumberToE164("+91 98765 43210", "IN"))
        assertEquals("+919876543210", localNumberToE164("0091 9876543210", "IN"))
        assertEquals("+12025550123", localNumberToE164("(202) 555-0123", "US"))
        assertEquals("+447911123456", localNumberToE164("07911 123456", "GB"))
    }

    @Test fun e164_fallback_declines_unknown_country_and_implausible_digits() {
        assertNull(localNumberToE164("9876543210", "ZZ"))
        assertNull(localNumberToE164("123", "IN"))
        assertNull(localNumberToE164("", "IN"))
        assertNull(localNumberToE164("   ", "IN"))
        assertNull(localNumberToE164("+123", "IN"))
    }

}
