package com.orithos.modules.order;

import org.apache.ibatis.annotations.Update;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OrderMapperTest {
    @Test
    void markingSentRecordsFirstTransitionActorAndPreservesTimestampOnRetries() throws Exception {
        Method method = OrderMapper.class.getMethod("markSent", Long.class, Long.class, Long.class);
        String sql = String.join(" ", method.getAnnotation(Update.class).value())
                .replaceAll("\\s+", " ")
                .toLowerCase();

        assertTrue(sql.contains("sent_at = case when status = 'open' then now() else sent_at end"));
        assertTrue(sql.contains("sent_by_id = case when status = 'open' then #{sentbyid} else sent_by_id end"));
        assertTrue(sql.contains("type = 'order'"));
        assertTrue(sql.contains("status in ('open', 'sent')"));
        assertTrue(sql.contains("vendor_id = #{vendorid}"));
    }
}
