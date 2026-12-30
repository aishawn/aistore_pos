package com.orithos.modules.ai.customer;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class CustomerPiiMaskTest {

    @Test
    void australianMobileAndLandlineDigitsKeepOnlyPrefixAndLastThree() {
        assertEquals("041****001", CustomerPiiMask.phone("0412 000 001"));
        assertEquals("039****001", CustomerPiiMask.phone("03 9000 0001"));
        assertEquals("040****000", CustomerPiiMask.phone("0400000000"));
        assertEquals("****", CustomerPiiMask.phone("1234"));
        assertNull(CustomerPiiMask.phone(null));
    }

    @Test
    void emailKeepsFirstAndLastLocalCharacterAndTheDomain() {
        assertEquals("z***g@example.com", CustomerPiiMask.email("zhang@example.com"));
        assertEquals("a***x@example.com", CustomerPiiMask.email("alex@example.com"));
        assertEquals("*@example.com", CustomerPiiMask.email("z@example.com"));
        assertEquals("j***e@example.com", CustomerPiiMask.email("jane@example.com"));
        assertEquals("****", CustomerPiiMask.email("not-an-email"));
    }

    @Test
    void revisionValuesAreMaskedOnlyForContactFields() {
        assertEquals("041****000", CustomerPiiMask.revisionValue("phone", "0412000000"));
        assertEquals("a***x@example.com", CustomerPiiMask.revisionValue("email", "alex@example.com"));
        assertEquals("张三", CustomerPiiMask.revisionValue("name", "张三"));
        assertEquals("VIP", CustomerPiiMask.revisionValue(null, "VIP"));
    }
}
