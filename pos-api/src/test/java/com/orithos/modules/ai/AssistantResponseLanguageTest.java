package com.orithos.modules.ai;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AssistantResponseLanguageTest {

    @AfterEach
    void clearPreference() {
        AssistantResponseLanguage.clear();
    }

    @Test
    void explicitChinesePreferenceOverridesAnEnglishQuestion() {
        assertTrue(AssistantResponseLanguage.isChinese("zh", "Today's sales"));
        assertTrue(AssistantResponseLanguage.isChinese("ZH", "What was the average ticket yesterday?"));
    }

    @Test
    void explicitEnglishPreferenceWinsEvenOverAChineseQuestion() {
        assertFalse(AssistantResponseLanguage.isChinese("en", "今天的销售额是多少？"));
        assertFalse(AssistantResponseLanguage.isChinese("en", "Give me the customer phone number"));
    }

    @Test
    void explicitChinesePreferenceWinsOverAnEnglishQuestion() {
        assertTrue(AssistantResponseLanguage.isChinese("zh", "Today's sales"));
        assertTrue(AssistantResponseLanguage.isChinese("zh", "What was the average ticket yesterday?"));
    }

    @Test
    void autoFollowsTheQuestionScriptAndInvalidValuesFallBackToAuto() {
        assertTrue(AssistantResponseLanguage.isChinese("auto", "今天的销售额"));
        assertFalse(AssistantResponseLanguage.isChinese("auto", "Today's sales"));
        assertFalse(AssistantResponseLanguage.isChinese("something-else", "Today's sales"));
        assertTrue(AssistantResponseLanguage.isChinese(null, "今天营业额多少"));
    }

    @Test
    void boundPreferenceAppliesToDeterministicRenderersUntilCleared() {
        AssistantResponseLanguage.bind("zh");
        assertTrue(AssistantResponseLanguage.isChinese("Show customers"));

        AssistantResponseLanguage.bind("en");
        assertFalse(AssistantResponseLanguage.isChinese("查询客户"));
        assertFalse(AssistantResponseLanguage.isChinese("Show customers"));

        AssistantResponseLanguage.clear();
        assertTrue(AssistantResponseLanguage.isChinese("查询客户"));
    }
}
