package org.bank.common.security.logging;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

class SensitiveDataMaskerTest {

    @Test
    void masksBearerTokenAndJwt() {
        String jwt = "eyJhbGciOiJSUzI1NiJ9.eyJzdWIiOiIxMjMifQ.c2lnbmF0dXJl";
        assertEquals("called with Bearer ***", SensitiveDataMasker.mask("called with Bearer " + jwt));
        assertEquals("Authorization: *** ***", SensitiveDataMasker.mask("Authorization: Bearer " + jwt));
        assertFalse(SensitiveDataMasker.mask("token was " + jwt + " ok").contains("eyJ"));
    }

    @Test
    void masksKeyValueSecrets() {
        assertEquals("login password=*** user=bob", SensitiveDataMasker.mask("login password=hunter2 user=bob"));
        assertEquals("{\"clientSecret\": \"***\"}", SensitiveDataMasker.mask("{\"clientSecret\": \"abc123\"}"));
        assertEquals("otp: ***", SensitiveDataMasker.mask("otp: 123456"));
    }

    @Test
    void masksNationalIdAndCardKeepingLastFour() {
        assertEquals("id **********9507 seen", SensitiveDataMasker.mask("id 12345678909507 seen"));
        assertEquals("card ************1111", SensitiveDataMasker.mask("card 4111111111111111"));
    }

    @Test
    void leavesOrdinaryTextAndShortNumbersAlone() {
        assertEquals("Account ACC001000000004 balance 500", SensitiveDataMasker.mask("Account ACC001000000004 balance 500"));
        assertNull(SensitiveDataMasker.mask(null));
    }
}
