package com.orithos.modules.ai.context;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AnswerRewriteSupportTest {

    @Test
    void recognisesFormatOnlyFollowUps() {
        assertEquals(AnswerRewriteSupport.MODE_TABLE, AnswerRewriteSupport.rewriteMode("把上面的结果做成表格"));
        assertEquals(AnswerRewriteSupport.MODE_TABLE, AnswerRewriteSupport.rewriteMode("Show the above as a table"));
        assertEquals(AnswerRewriteSupport.MODE_ENGLISH, AnswerRewriteSupport.rewriteMode("换成英文说"));
        assertEquals(AnswerRewriteSupport.MODE_ENGLISH, AnswerRewriteSupport.rewriteMode("Say it in English."));
        assertEquals(AnswerRewriteSupport.MODE_ONE_SENTENCE, AnswerRewriteSupport.rewriteMode("不要报表，用一句话说"));
        assertEquals(AnswerRewriteSupport.MODE_BULLETS, AnswerRewriteSupport.rewriteMode("用要点形式列出来"));
        assertEquals(AnswerRewriteSupport.MODE_PLAIN, AnswerRewriteSupport.rewriteMode("说人话"));
    }

    @Test
    void doesNotTreatNewDataQuestionsAsRewrites() {
        assertNull(AnswerRewriteSupport.rewriteMode("昨天的销量做成表格"));
        assertNull(AnswerRewriteSupport.rewriteMode("把上周的复盘做成表格"));
        assertNull(AnswerRewriteSupport.rewriteMode("1330和5084哪个贵"));
        assertNull(AnswerRewriteSupport.rewriteMode("库存值多少钱"));
        assertNull(AnswerRewriteSupport.rewriteMode("昨天销量如何"));
        assertNull(AnswerRewriteSupport.rewriteMode(""));
        assertNull(AnswerRewriteSupport.rewriteMode(null));
    }

    @Test
    void rewritePromptCarriesThePreviousAnswerAndInstruction() {
        String prompt = AnswerRewriteSupport.userPrompt(AnswerRewriteSupport.MODE_TABLE, "做成表格", "昨天销售额 A$3,982.76。");
        assertTrue(prompt.contains("做成表格"));
        assertTrue(prompt.contains("Previous answer"));
        assertTrue(prompt.contains("昨天销售额 A$3,982.76。"));
        assertNull(AnswerRewriteSupport.rewriteMode("   "));
    }

    @Test
    void cleanAnswerStripsAnOuterFenceOnly() {
        assertEquals("A|B\n---|---", AnswerRewriteSupport.cleanAnswer("```markdown\nA|B\n---|---\n```"));
        assertEquals("plain text", AnswerRewriteSupport.cleanAnswer("plain text"));
        assertEquals("", AnswerRewriteSupport.cleanAnswer("   "));
    }

    @Test
    void unavailableMessageExplainsWhy() {
        assertNotNull(AnswerRewriteSupport.unavailableMessage(true));
        assertTrue(AnswerRewriteSupport.unavailableMessage(true).contains("没有可以改写的上一轮回答"));
        assertTrue(AnswerRewriteSupport.unavailableMessage(false).contains("no previous answer"));
    }
}
