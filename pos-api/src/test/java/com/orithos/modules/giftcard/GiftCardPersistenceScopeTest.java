package com.orithos.modules.giftcard;

import org.apache.ibatis.annotations.Select;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

class GiftCardPersistenceScopeTest {

    @Test
    void giftCardReadsAreScopedToTheCurrentVendorAndOutlet() throws Exception {
        for (String methodName : List.of("pageForOutlet", "countForOutlet", "findByIdAndOutlet")) {
            String sql = sql(methodName);
            assertTrue(sql.contains("o.vendor_id = #{vendorId}"), methodName);
            assertTrue(sql.contains("g.outlet_id = #{outletId}"), methodName);
        }
        assertTrue(sql("pageForOutlet").contains("LOWER(g.code)"));
        assertTrue(sql("pageForOutlet").contains("redeemedExpiredOnly"));
        assertTrue(sql("countForOutlet").contains("redeemedExpiredOnly"));
    }

    @Test
    void giftCardMovementsAreScopedToTheCurrentOutletAndCard() throws Exception {
        for (String methodName : List.of("pageMovementsForOutlet", "countMovementsForOutlet")) {
            String sql = sql(methodName);
            assertTrue(sql.contains("m.outlet_id = #{outletId}"), methodName);
            assertTrue(sql.contains("g.outlet_id = #{outletId}"), methodName);
            assertTrue(sql.contains("o.vendor_id = #{vendorId}"), methodName);
        }
    }

    private static String sql(String methodName) throws Exception {
        Method method = List.of(GiftCardMapper.class.getDeclaredMethods()).stream()
                .filter(candidate -> candidate.getName().equals(methodName))
                .findFirst()
                .orElseThrow();
        return String.join(" ", method.getAnnotation(Select.class).value());
    }
}
