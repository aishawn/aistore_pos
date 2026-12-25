package com.orithos.modules.ai.context;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class CustomerQuestionScopeTest {

    @Test
    void buyerHeadcountQuestionsNeverBecomeProductQuantityOrAverageTicketQuestions() {
        for (String question : new String[] {
                "有多少人买这个商品昨天？",
                "昨天有多少人买东西？",
                "昨天有多少位顾客购买？",
                "有多少客户买过Peroni？",
                "昨天最多人买的商品是哪个？",
                "How many people bought this product yesterday?",
                "How many customers purchased yesterday?",
                "Which product do most people buy?"
        }) {
            assertEquals(CustomerQuestionScope.Kind.BUYER_HEADCOUNT,
                    CustomerQuestionScope.classify(question), question);
        }
    }

    @Test
    void customerRankingLoyaltyAndPreferenceQuestionsAreRecognised() {
        for (String question : new String[] {
                "我说哪个客户喜欢在我们家买商品?",
                "哪些客户买得最多？",
                "最近30天哪个客户买得最多？",
                "上个月客户消费排行",
                "哪些客户最常来买？",
                "哪些客户最忠诚？",
                "客户最喜欢哪种啤酒？",
                "客户买得最多的商品是什么？",
                "哪些客户买过Peroni？",
                "昨天客户消费了多少？",
                "哪些客户喜欢Peroni？",
                "Who are our most loyal customers?",
                "Which customers bought Peroni?",
                "Top customers by spend this month",
                "Which customers prefer our beer?",
                "Who bought Peroni yesterday?"
        }) {
            assertEquals(CustomerQuestionScope.Kind.CUSTOMER_ANALYTICS,
                    CustomerQuestionScope.classify(question), question);
        }
    }

    @Test
    void plainCustomerLookupAndContactPrivacyRequestsStayOnTheirOwnPaths() {
        for (String question : new String[] {
                "查询客户",
                "打开客户列表",
                "搜索客户 John",
                "总共有多少客户？",
                "Show customers",
                "Search customer John",
                "How many customers do we have?",
                "列出最近购买的客户手机号和邮箱",
                "哪些客户有邮箱？",
                "有哪些商品需要补货？"
        }) {
            assertNull(CustomerQuestionScope.classify(question), question);
        }
    }
}
