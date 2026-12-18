package com.orithos.modules.promotion;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

class PromotionPersistenceScopeTest {

    @Test
    void promotionReadsAreScopedToTheCurrentVendorAndOutlet() throws Exception {
        for (String methodName : List.of("pageForOutlet", "countForOutlet",
                "findByIdAndOutlet", "findCriteriaByPromotionIdForOutlet")) {
            String sql = selectSql(PromotionMapper.class, methodName);
            assertTrue(sql.contains("o.vendor_id = #{vendorId}"), methodName);
            assertTrue(sql.contains("p.outlet_id = #{outletId}"), methodName);
        }
        assertTrue(selectSql(PromotionMapper.class, "pageForOutlet").contains("CASE WHEN #{active}"));
        assertTrue(selectSql(PromotionMapper.class, "countForOutlet").contains("CASE WHEN #{active}"));
    }

    @Test
    void promotionCategoryReadsAreScopedToTheCurrentVendorAndOutlet() throws Exception {
        for (String methodName : List.of("findAllForOutlet", "findByIdAndOutlet")) {
            String sql = selectSql(PromotionCategoryMapper.class, methodName);
            assertTrue(sql.contains("o.vendor_id = #{vendorId}"), methodName);
            assertTrue(sql.contains("pc.outlet_id = #{outletId}"), methodName);
        }
    }

    @Test
    void promotionCategoryWritesStampAndGuardTheOutlet() throws Exception {
        assertTrue(insertSql(PromotionCategoryMapper.class, "insert")
                .contains("outlet_id"));
        assertTrue(insertSql(PromotionCategoryMapper.class, "insert")
                .contains("#{outletId}"));

        for (String methodName : List.of("update", "softDelete")) {
            String sql = updateSql(PromotionCategoryMapper.class, methodName);
            assertTrue(sql.contains("o.vendor_id=#{vendorId}"), methodName);
            assertTrue(sql.contains("outlet_id=#{outletId}"), methodName);
        }
    }

    private static String selectSql(Class<?> type, String methodName) throws Exception {
        return String.join(" ", find(type, methodName).getAnnotation(Select.class).value());
    }

    private static String insertSql(Class<?> type, String methodName) throws Exception {
        return String.join(" ", find(type, methodName).getAnnotation(Insert.class).value());
    }

    private static String updateSql(Class<?> type, String methodName) throws Exception {
        return String.join(" ", find(type, methodName).getAnnotation(Update.class).value());
    }

    private static Method find(Class<?> type, String methodName) {
        return List.of(type.getDeclaredMethods()).stream()
                .filter(candidate -> candidate.getName().equals(methodName))
                .findFirst()
                .orElseThrow();
    }
}
