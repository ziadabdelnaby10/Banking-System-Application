package org.bank.audit.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AuditResponseMaskerTest {

    @Test
    void anIpv4AddressLosesItsLastOctet() {
        assertEquals("10.1.2.*", AuditResponseMasker.maskIp("10.1.2.3"));
    }

    @Test
    void anIpv6AddressKeepsOnlyItsFirstTwoGroups() {
        assertEquals("2001:db8:*", AuditResponseMasker.maskIp("2001:db8:1::5"));
    }

    @Test
    void anythingUnexpectedIsFullyHidden() {
        assertEquals("*", AuditResponseMasker.maskIp("localhost"));
    }
}
