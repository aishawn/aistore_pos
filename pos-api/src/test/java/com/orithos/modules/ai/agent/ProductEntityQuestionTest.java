package com.orithos.modules.ai.agent;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProductEntityQuestionTest {

    @Test
    void recognisesReadOnlyProductIdentityQuestions() {
        assertTrue(ProductEntityQuestion.matches("1330是什么商品?"));
        assertTrue(ProductEntityQuestion.matches("1330是什么商品"));
        assertTrue(ProductEntityQuestion.matches("5084和1330的区别"));
        assertTrue(ProductEntityQuestion.matches("5084和1330有什么区别"));
        assertTrue(ProductEntityQuestion.matches("帮我查一下5084的价格"));
        assertTrue(ProductEntityQuestion.matches("what is product 5084"));
        assertTrue(ProductEntityQuestion.matches("what is 5084?"));
        assertTrue(ProductEntityQuestion.matches("what does 1330 mean?"));
        assertTrue(ProductEntityQuestion.matches("compare 5084 and 1330"));
        assertTrue(ProductEntityQuestion.matches("5084 vs 1330"));
        assertTrue(ProductEntityQuestion.matches("Maltesers 多少钱"));
        assertTrue(ProductEntityQuestion.matches("5084 卖多少钱"));
        assertTrue(ProductEntityQuestion.matches("How much is the Shiraz?"));
        assertTrue(ProductEntityQuestion.matches("What's the price of 5084?"));
    }

    @Test
    void doesNotStealReportWriteOrGeneralQuestions() {
        assertFalse(ProductEntityQuestion.matches("what was the top product"));
        assertFalse(ProductEntityQuestion.matches("What does sales90d mean?"));
        assertFalse(ProductEntityQuestion.matches("How much stock is left?"));
        assertFalse(ProductEntityQuestion.matches("What is the best selling product?"));
        assertFalse(ProductEntityQuestion.matches("What is the GST rate?"));
        assertFalse(ProductEntityQuestion.matches("How many products do we have?"));
        assertFalse(ProductEntityQuestion.matches("show me product 5084"));
        assertFalse(ProductEntityQuestion.matches("修改1330的价格"));
        assertFalse(ProductEntityQuestion.matches("delete product 5084"));
        assertFalse(ProductEntityQuestion.matches("5084的库存有多少"));
        assertFalse(ProductEntityQuestion.matches("最近采购了什么商品，目前商品的状态"));
        assertFalse(ProductEntityQuestion.matches("1330销量怎么样"));
        assertFalse(ProductEntityQuestion.matches("你好"));
        assertFalse(ProductEntityQuestion.matches(""));
        assertFalse(ProductEntityQuestion.matches(null));
    }

    @Test
    void extractsTheSingleProductTermOfIdentityQuestions() {
        assertEquals("1330", ProductEntityQuestion.singleIdentityTerm("1330是什么商品?"));
        assertEquals("5084", ProductEntityQuestion.singleIdentityTerm("帮我查一下5084的价格"));
        assertEquals("5084", ProductEntityQuestion.singleIdentityTerm("what is product 5084"));
        assertEquals("1330", ProductEntityQuestion.singleIdentityTerm("what does 1330 mean?"));
        assertEquals("Maltesers", ProductEntityQuestion.singleIdentityTerm("Maltesers 多少钱"));
        assertEquals("5084", ProductEntityQuestion.singleIdentityTerm("5084 卖多少钱"));
        assertEquals("Shiraz", ProductEntityQuestion.singleIdentityTerm("How much is the Shiraz?"));
        assertNull(ProductEntityQuestion.singleIdentityTerm("5084和1330的区别"));
        assertNull(ProductEntityQuestion.singleIdentityTerm("compare 5084 and 1330"));
        assertNull(ProductEntityQuestion.singleIdentityTerm("最近采购了什么商品，目前商品的状态"));
        assertNull(ProductEntityQuestion.singleIdentityTerm(null));
    }
}
