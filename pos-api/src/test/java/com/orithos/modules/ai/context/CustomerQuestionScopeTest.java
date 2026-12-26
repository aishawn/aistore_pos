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
                "最近购买最多的用户是谁？",
                "最近购买最多的消费者",
                "哪些用户买了 Peroni？",
                "Who are our most loyal customers?",
                "Which users spent the most this month?",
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
                "客户总数是多少？",
                "客户有多少个？",
                "What is the total customer count?",
                "Total number of customers",
                "Show customers",
                "Search customer John",
                "How many customers do we have?",
                "有哪些商品需要补货？"
        }) {
            assertNull(CustomerQuestionScope.classify(question), question);
        }
    }

    @Test
    void contactDetailRequestsShareOneCustomerVocabularyAcrossLanguages() {
        for (String question : new String[] {
                "最近购买最多的用户的手机号",
                "最近购买最多的用户的手机号码",
                "最近购买最多的会员电话",
                "最近购买最多的消费者的联系电话",
                "买得最多的人的手机号",
                "top customers 手机号",
                "Give me the mobile numbers of our top 10 customers",
                "Who bought the most? Give me their phone number.",
                "列出最近购买的客户手机号和邮箱",
                "哪些客户有邮箱？"
        }) {
            assertEquals(CustomerQuestionScope.Kind.CONTACT_DETAILS,
                    CustomerQuestionScope.classify(question), question);
            assertEquals(true, CustomerQuestionScope.isContactDetailsRequest(question), question);
        }
        for (String question : new String[] {
                "What is the store phone number?",
                "Which products sold the most?",
                "最近购买最多的用户是谁？"
        }) {
            assertEquals(false, CustomerQuestionScope.isContactDetailsRequest(question), question);
        }
    }

    @Test
    void userAsTheBuyerDoesNotTurnAProductQuestionIntoLinkingCustomers() {
        for (String question : new String[] {
                "用户购买最多的商品是哪个？",
                "消费最多的商品是什么？",
                "Which products do users buy the most?",
                "哪个商品是用户买得最多的？"
        }) {
            assertNull(CustomerQuestionScope.classify(question), question);
        }
    }
}
