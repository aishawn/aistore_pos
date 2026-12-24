package com.orithos.modules.ai.configstore;

import org.apache.ibatis.annotations.Select;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The live PostgreSQL ai_* tables store enabled as a real BOOLEAN. Comparing a
 * boolean with the MySQL-style integer 1 throws "operator does not exist"; the
 * config service's null-safe loader then silently caches zero intents/slots.
 * This guards every enabled lookup against reintroducing that failure.
 */
class AiConfigMapperSqlTest {

    @Test
    void enabledFiltersUseSqlBooleanLiterals() throws Exception {
        assertBooleanFilter(AiIntentMapper.class.getMethod("findEnabled"));
        assertBooleanFilter(AiSlotMapper.class.getMethod("findEnabled"));
        assertBooleanFilter(AiSlotValueMapper.class.getMethod("findEnabled"));
        assertBooleanFilter(AiSlotValueMapper.class.getMethod("findEnabledBySlot", String.class));
        assertBooleanFilter(AiPromptMapper.class.getMethod("findEnabledByCode", String.class));
    }

    private static void assertBooleanFilter(Method method) {
        Select select = method.getAnnotation(Select.class);
        String sql = String.join(" ", select.value());
        assertTrue(sql.contains("enabled = TRUE"), method.getName() + ": " + sql);
        assertFalse(sql.matches("(?is).*enabled\\s*=\\s*1(?:\\D|$).*"), method.getName() + ": " + sql);
    }
}
