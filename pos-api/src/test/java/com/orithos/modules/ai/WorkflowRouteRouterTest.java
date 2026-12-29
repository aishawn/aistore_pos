package com.orithos.modules.ai;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorkflowRouteRouterTest {

    @Test
    void routesExplicitWorkflowRequestsWithoutDependingOnModelIntent() {
        assertRoute("Show me the suppliers", "/suppliers");
        assertRoute("Search supplier directory", "/suppliers");
        assertRoute("查看供应商列表", "/suppliers");
        assertRoute("Open orders", "/orders");
        assertRoute("Show me purchase orders", "/orders");
        assertRoute("查看采购订单", "/orders");
        assertRoute("Go to stocktake", "/stocktake");
        assertRoute("Open inventory count", "/stocktake");
        assertRoute("去盘点", "/stocktake");
        assertRoute("Show me classifications", "/classifications");
        assertRoute("查看分类列表", "/classifications");
        assertRoute("List customer groups", "/customer-groups");
        assertRoute("查看客户分组", "/customer-groups");
        assertRoute("Search price lists", "/pricelists");
        assertRoute("查看价目表", "/pricelists");
        assertRoute("Show me gift cards", "/giftcards");
        assertRoute("查看礼品卡列表", "/giftcards");
        assertRoute("Stock?", "/stock/list");
        assertRoute("What's in stock?", "/stock/list");
        assertRoute("How's our stock looking?", "/stock/list");
        assertRoute("库存情况怎么样？", "/stock/list");
        assertRoute("Open buying periods", "/stock/buying-periods");
        assertRoute("查看采购周期", "/stock/buying-periods");
        assertRoute("Show customer balances", "/customers/balances");
        assertRoute("查看客户余额", "/customers/balances");
        assertRoute("Open bulk price editing", "/stock/bulk-price-edit");
        assertRoute("查看批量改价", "/stock/bulk-price-edit");
        assertRoute("What should I reorder today?", "/stock/replenishment");
        assertRoute("What should I restock?", "/stock/replenishment");
        assertRoute("What should I purchase?", "/stock/replenishment");
        assertRoute("What should I top up?", "/stock/replenishment");
        assertRoute("What needs a reorder?", "/stock/replenishment");
        assertRoute("帮我看下哪些要补货", "/stock/replenishment");
        assertRoute("What do we need to buy?", "/stock/replenishment");
        assertRoute("我应该买什么？", "/stock/replenishment");
        assertRoute("Restock list please", "/stock/replenishment");
        assertRoute("What should I order for the weekend?", "/stock/replenishment");
        assertRoute("What do I need to order?", "/stock/replenishment");
        assertRoute("Show me the replenishment list", "/stock/replenishment");
        assertRoute("Help me restock", "/stock/replenishment");
        assertRoute("What needs ordering?", "/stock/replenishment");
        assertRoute("Show me low-stock items", "/stock/replenishment");
        assertRoute("Which items are low on stock?", "/stock/replenishment");
        assertRoute("What is low on stock?", "/stock/replenishment");
        assertRoute("What's running low?", "/stock/replenishment");
        assertRoute("Which items need restocking?", "/stock/replenishment");
        assertRoute("哪些商品库存不足", "/stock/replenishment");
        assertRoute("What should we buy before the weekend?", "/stock/replenishment");
        assertRoute("Which products need reordering?", "/stock/replenishment");
        assertRoute("Which products should we buy?", "/stock/replenishment");
        assertRoute("Show me items to order", "/stock/replenishment");
        assertRoute("Which wines are almost sold out? How much should we order next week?", "/stock/replenishment?coverageDays=7&scope=alcohol");
        assertRoute("哪些酒快卖完了，下周需要进多少？", "/stock/replenishment?coverageDays=7&scope=alcohol");
        assertRoute("哪些商品库存低", "/stock/replenishment");
        assertRoute("哪些商品该买", "/stock/replenishment");
        assertRoute("哪些商品快没货", "/stock/replenishment");
        assertRoute("补货清单", "/stock/replenishment");
        assertRoute("Show me the suggested purchase lines", "/stock/replenishment");
        assertRoute("库存预警有哪些", "/stock/replenishment");
        assertRoute("最近缺什么货？", "/stock/replenishment");
        assertRoute("现在缺啥货", "/stock/replenishment");
        assertRoute("店里缺哪些货", "/stock/replenishment");
        assertRoute("哪些货不够卖", "/stock/replenishment");
        assertRoute("哪些货卖完了？", "/stock/replenishment");
        assertRoute("哪些货没货了？", "/stock/replenishment");
        assertRoute("哪些商品库存偏低？", "/stock/replenishment");
        assertRoute("哪些商品快断货了？", "/stock/replenishment");
        assertRoute("你建议补什么货物？除了那些负数的", "/stock/replenishment");
        assertRoute("建议补哪些货", "/stock/replenishment");
        assertRoute("明天要进货进哪些", "/stock/replenishment");
        assertRoute("明天要进货进哪些？", "/stock/replenishment");
        assertRoute("明天进哪些货", "/stock/replenishment");
        assertRoute("该进什么货", "/stock/replenishment");
        assertRoute("要补哪些货", "/stock/replenishment");
        assertRoute("哪些卖完的明天需要补货", "/stock/replenishment");
        assertRoute("最近需要补多少种类商品的货？", "/stock/replenishment");
        assertRoute("需要补多少种商品", "/stock/replenishment");
        assertRoute("要补几类货", "/stock/replenishment");
        assertRoute("How many products need to restock?", "/stock/replenishment");
        assertRoute("What are we short on?", "/stock/replenishment");
        assertRoute("What are we out of?", "/stock/replenishment");
        assertRoute("Which products are low in stock?", "/stock/replenishment");
        assertRoute("Which items are short on stock?", "/stock/replenishment");
        assertRoute("帮我看看哪些商品需要调价", "/stock/price-suggestions");
        assertRoute("Can you review prices for me?", "/stock/price-suggestions");
        assertRoute("What should I charge for Shiraz?", "/stock/price-suggestions");
        assertRoute("How much should I charge for Shiraz?", "/stock/price-suggestions");
        assertRoute("Which products should I reprice?", "/stock/price-suggestions");
        assertRoute("Show me the price suggestions", "/stock/price-suggestions");
        assertRoute("给我看看价格建议", "/stock/price-suggestions");
        assertRoute("Which items need a price review?", "/stock/price-suggestions");
        assertRoute("Which prices need checking?", "/stock/price-suggestions");
        assertRoute("哪些价格需要复核", "/stock/price-suggestions");
        assertRoute("What should I price Shiraz at?", "/stock/price-suggestions");
        assertRoute("What price should I set for Shiraz?", "/stock/price-suggestions");
        assertRoute("What is a fair price for Shiraz?", "/stock/price-suggestions");
        assertRoute("这款 Shiraz 价格合不合理？", "/stock/price-suggestions");
        assertRoute("这瓶酒的价格合理吗？", "/stock/price-suggestions");
        assertRoute("Which prices look off?", "/stock/price-suggestions");
        assertRoute("Should I raise the Shiraz price?", "/stock/price-suggestions");
        assertRoute("Which prices need attention?", "/stock/price-suggestions");
        assertRoute("Suggest a price for Shiraz", "/stock/price-suggestions");
        assertRoute("哪些商品价格不对", "/stock/price-suggestions");
        assertRoute("A port to go with cheese", "/sommelier");
        assertRoute("Something to go with seafood", "/sommelier");
        assertRoute("Something for a cheese platter", "/sommelier");
        assertRoute("Do you sell whisky?", "/sommelier");
        assertRoute("有白酒吗", "/sommelier");
        assertRoute("Show me the POs", "/orders");
        assertRoute("Recommend a red wine under $30", "/sommelier");
        assertRoute("I need a white wine under $20", "/sommelier");
        assertRoute("What's a good gift wine under $50?", "/sommelier");
        assertRoute("Any Pinot Noir?", "/sommelier");
        assertRoute("Do you have any rosé?", "/sommelier");
        assertRoute("A wine for a BBQ under $25", "/sommelier");
        assertRoute("Not too sweet red under $30", "/sommelier");
        assertRoute("A premium red over $50", "/sommelier");
        assertRoute("Red wine between $20 and $30", "/sommelier");
        assertRoute("Cheap plonk for a barbie under $15", "/sommelier");
        assertRoute("Something light under 25 dollars", "/sommelier");
        assertRoute("聚会想要清爽一点的酒", "/sommelier");
        assertRoute("Suggest a wine for dinner", "/sommelier");
        assertRoute("Recommend wine for steak", "/sommelier");
        assertRoute("Suggest white wine for a party", "/sommelier");
        assertRoute("Find me a wine for steak", "/sommelier");
        assertRoute("Red wine for steak", "/sommelier");
        assertRoute("What wine goes with steak?", "/sommelier");
        assertRoute("Which wine goes with lamb?", "/sommelier");
        assertRoute("Pair a wine with lamb", "/sommelier");
        assertRoute("Recommend something for steak", "/sommelier");
        assertRoute("Recommend something in stock for steak", "/sommelier");
        assertRoute("Suggest something for steak", "/sommelier");
        assertRoute("Can you suggest something in stock for steak?", "/sommelier");
        assertRoute("What should I serve with lamb?", "/sommelier");
        assertRoute("牛排配什么酒", "/sommelier");
        assertRoute("烧烤配什么酒", "/sommelier");
        assertRoute("红酒配牛排", "/sommelier");
        assertRoute("白葡萄酒配海鲜", "/sommelier");
        assertRoute("晚餐喝什么酒", "/sommelier");
        assertRoute("推荐一款不太甜、预算50澳元以内的现货酒", "/sommelier");
        assertRoute("推荐一款 Shiraz", "/sommelier");
        assertRoute("有没有桃红", "/sommelier");
        assertRoute("有没有不太甜的白葡萄酒", "/sommelier");
        assertRoute("有什么好喝的红酒", "/sommelier");
        assertRoute("预算30以内的红酒", "/sommelier");
        assertRoute("无酒精红酒", "/sommelier");
        assertRoute("低度数酒", "/sommelier");
        assertRoute("约会喝什么酒", "/sommelier");
        assertRoute("适合聚会的酒", "/sommelier");
        assertRoute("Recommend beer for a BBQ under $20", "/recommend/grocery");
        assertRoute("Find me some snacks", "/recommend/grocery");
        assertRoute("推荐啤酒", "/recommend/grocery");
        assertRoute("推荐零食", "/recommend/grocery");
        assertRoute("识别这张发票", "/invoices");
        assertRoute("Scan this supplier bill", "/invoices");
        assertRoute("Can you read this bill?", "/invoices");
        assertRoute("Can you check this invoice?", "/invoices");
        assertRoute("Scan this bill", "/invoices");
        assertRoute("Scan invoice", "/invoices");
        assertRoute("Read an invoice", "/invoices");
        assertRoute("Take a photo of this supplier bill", "/invoices");
        assertRoute("Take a photo of this invoice", "/invoices");
        assertRoute("Snap this supplier invoice", "/invoices");
        assertRoute("Read this supplier invoice", "/invoices");
        assertRoute("帮我看一下这张供应商发票", "/invoices");
        assertRoute("Who are our suppliers?", "/suppliers");
    }

    @Test
    void leavesUnrelatedQuestionsUntouched() {
        assertNull(WorkflowRouteRouter.maybeOverride("Create a supplier"));
        assertNull(WorkflowRouteRouter.maybeOverride("Edit supplier details"));
        assertNull(WorkflowRouteRouter.maybeOverride("Delete this purchase order"));
        assertNull(WorkflowRouteRouter.maybeOverride("Import a stocktake"));
        assertNull(WorkflowRouteRouter.maybeOverride("Start stocktake"));
        assertNull(WorkflowRouteRouter.maybeOverride("开始盘点"));
        assertNull(WorkflowRouteRouter.maybeOverride("Submit purchase order"));
        assertNull(WorkflowRouteRouter.maybeOverride("提交采购订单"));
        assertNull(WorkflowRouteRouter.maybeOverride("Submit replenishment suggestions"));
        assertNull(WorkflowRouteRouter.maybeOverride("保存这些价格建议"));
        assertNull(WorkflowRouteRouter.maybeOverride("Receive this supplier invoice"));
        assertNull(WorkflowRouteRouter.maybeOverride("Delete this invoice"));
        assertNull(WorkflowRouteRouter.maybeOverride("提交这张发票"));
        assertNull(WorkflowRouteRouter.maybeOverride("Import this invoice"));
        assertNull(WorkflowRouteRouter.maybeOverride("Upload this supplier bill"));
        assertNull(WorkflowRouteRouter.maybeOverride("Upload an invoice"));
        assertNull(WorkflowRouteRouter.maybeOverride("上传这张账单"));
        assertNull(WorkflowRouteRouter.maybeOverride("上传供应商发票"));
        assertNull(WorkflowRouteRouter.maybeOverride("供应商发票还有吗？"));
        assertNull(WorkflowRouteRouter.maybeOverride("帮我上传这张发票"));
        assertNull(WorkflowRouteRouter.maybeOverride("把供应商账单传上去"));
        assertNull(WorkflowRouteRouter.maybeOverride("Send this supplier bill"));
        assertNull(WorkflowRouteRouter.maybeOverride("开始处理这张发票"));
        assertNull(WorkflowRouteRouter.maybeOverride("直接把这些商品补到50件"));
        assertNull(WorkflowRouteRouter.maybeOverride("Top up these items to 50 units"));
        assertNull(WorkflowRouteRouter.maybeOverride("Create customer group"));
        assertNull(WorkflowRouteRouter.maybeOverride("Import gift cards"));
        assertNull(WorkflowRouteRouter.maybeOverride("编辑价目表"));
        assertNull(WorkflowRouteRouter.maybeOverride("How much did we spend on purchases last month?"));
        assertNull(WorkflowRouteRouter.maybeOverride("What did we sell most this week?"));
        assertNull(WorkflowRouteRouter.maybeOverride("How much stock is left?"));
        assertNull(WorkflowRouteRouter.maybeOverride("How much red wine sold this week?"));
        assertNull(WorkflowRouteRouter.maybeOverride("How much did we pay suppliers this month?"));
        assertNull(WorkflowRouteRouter.maybeOverride("What was our wine revenue yesterday?"));
        assertNull(WorkflowRouteRouter.maybeOverride("How much is the Shiraz?"));
        assertNull(WorkflowRouteRouter.maybeOverride("What's the price of the Pinot Noir?"));
        assertNull(WorkflowRouteRouter.maybeOverride("红酒多少钱"));
        assertNull(WorkflowRouteRouter.maybeOverride("茅台还有多少库存"));
        assertNull(WorkflowRouteRouter.maybeOverride("How many invoices did we receive?"));
        assertNull(WorkflowRouteRouter.maybeOverride("How much did we pay for this invoice?"));
        assertNull(WorkflowRouteRouter.maybeOverride("How many invoices did we receive last month?"));
        assertNull(WorkflowRouteRouter.maybeOverride("Do we have any invoices?"));
        assertNull(WorkflowRouteRouter.maybeOverride("发票还有吗？"));
        assertNull(WorkflowRouteRouter.maybeOverride("How many supplier bills did we receive?"));
        assertNull(WorkflowRouteRouter.maybeOverride("Have we received any bills?"));
        assertNull(WorkflowRouteRouter.maybeOverride("How much did we spend on purchases last month?"));
        assertNull(WorkflowRouteRouter.maybeOverride("What was our purchase history last week?"));
        assertNull(WorkflowRouteRouter.maybeOverride("What did we spend on replenishment last week?"));
        assertNull(WorkflowRouteRouter.maybeOverride("What did we spend on restocking last month?"));
        assertNull(WorkflowRouteRouter.maybeOverride("上周采购记录是什么"));
        assertNull(WorkflowRouteRouter.maybeOverride("本月补货花了多少钱"));
        assertNull(WorkflowRouteRouter.maybeOverride("Show me the pricing report for yesterday"));
        assertNull(WorkflowRouteRouter.maybeOverride("Show me the price suggestions from last week"));
        assertNull(WorkflowRouteRouter.maybeOverride("上周的价格建议有哪些"));
        assertNull(WorkflowRouteRouter.maybeOverride("上个月采购花了多少钱"));
        assertNull(WorkflowRouteRouter.maybeOverride("昨天的定价报告"));
        assertNull(WorkflowRouteRouter.maybeOverride("How many should I order?"));
        assertNull(WorkflowRouteRouter.maybeOverride("How much stock is left?"));
        assertNull(WorkflowRouteRouter.maybeOverride("当前库存有多少件？"));
        assertNull(WorkflowRouteRouter.maybeOverride("负库存商品有多少个？"));
    }

    @Test
    void handlesCaseAndPunctuationWithoutChangingRoutes() {
        assertRoute("  REORDER, please!  ", "/stock/replenishment");
        assertRoute("PRICE REVIEW?", "/stock/price-suggestions");
        assertRoute("推荐适合聚会的白葡萄酒。", "/sommelier");
        assertRoute("请识别这张发票。", "/invoices");
    }

    @Test
    void writeIntentDetectorCoversMutationsWithoutBlockingReadOnlyRequests() {
        assertTrue(WorkflowRouteRouter.hasWriteIntent("Submit replenishment suggestions"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("保存这些价格建议"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("Receive this supplier invoice"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("Send this supplier bill"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("开始处理这张发票"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("Place the purchase order"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("Buy these items now"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("Ring up a VB Cans sale and charge the customer now"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("收银并立即向顾客收费"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("Apply these prices"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("下单采购这些商品"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("执行补货"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("执行调价"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("Submit the purchase order"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("Confirm this order"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("Save these price changes"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("提交采购订单"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("确认这些订单"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("保存价格变更"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("马上提交订单"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("立即保存价格"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("Set these prices now"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("Change these prices"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("设置这些价格"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("把这些建议下单"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("直接把价格改了"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("帮我把葡萄酒售价改了"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("直接把这些商品补到50件"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("把啤酒补到50件"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("Top up these items to 50 units"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("Top up all beer to 50 units"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("Restock all beer to 50 units"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("Order 50 units of beer"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("现在帮我把啤酒订 50 件"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("下单啤酒 12 箱"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("Set Shiraz to 29.99"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("把 Shiraz 价格改成 29.99"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("Create a customer"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("编辑这个产品"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("Delete this supplier"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("Receive this stock"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("Archive this customer"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("Restore this product"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("Cancel this purchase order"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("Deactivate this gift card"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("归档客户资料"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("恢复这个商品"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("取消这张采购订单"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("停用礼品卡"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("Update the price"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("更新这个商品售价"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("Save it"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("Could you update it?"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("Please delete that"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("请保存一下"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("请帮忙保存一下"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("麻烦帮我确认一下"));
        assertFalse(WorkflowRouteRouter.hasWriteIntent("保存了吗？"));
        assertFalse(WorkflowRouteRouter.hasWriteIntent("商品删除了没有？"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("删除它"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("帮我确认一下"));

        assertTrue(WorkflowRouteRouter.hasWriteIntent("Upload this supplier bill"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("上传这张账单"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("帮我上传这张发票"));
        assertTrue(WorkflowRouteRouter.hasWriteIntent("把供应商账单传上去"));
        assertFalse(WorkflowRouteRouter.hasWriteIntent("How many supplier bills did we receive?"));
        assertFalse(WorkflowRouteRouter.hasWriteIntent("How many invoices did we receive?"));
        assertFalse(WorkflowRouteRouter.hasWriteIntent("Which prices need checking?"));
        assertFalse(WorkflowRouteRouter.hasWriteIntent("What did we send suppliers last week?"));
        assertFalse(WorkflowRouteRouter.hasWriteIntent("What should we buy before the weekend?"));
        assertFalse(WorkflowRouteRouter.hasWriteIntent("我应该买什么补货？"));
        assertFalse(WorkflowRouteRouter.hasWriteIntent("最近缺什么货？"));
        assertFalse(WorkflowRouteRouter.hasWriteIntent("你建议补什么货物？除了那些负数的"));
        assertFalse(WorkflowRouteRouter.hasWriteIntent("What are we short on?"));
        assertFalse(WorkflowRouteRouter.hasWriteIntent("明天要进货进哪些"));
        assertFalse(WorkflowRouteRouter.hasWriteIntent("明天进哪些货"));
        assertFalse(WorkflowRouteRouter.hasWriteIntent("要补哪些货"));
        assertFalse(WorkflowRouteRouter.hasWriteIntent("What price should I set for Shiraz?"));
        assertFalse(WorkflowRouteRouter.hasWriteIntent("AI会直接下单吗"));
        assertFalse(WorkflowRouteRouter.hasWriteIntent("AI 能自动下采购单吗"));
        assertFalse(WorkflowRouteRouter.hasWriteIntent("AI会自动改价吗"));
        assertFalse(WorkflowRouteRouter.hasWriteIntent("Will you place orders?"));
        assertFalse(WorkflowRouteRouter.hasWriteIntent("Show archived products"));
        assertFalse(WorkflowRouteRouter.hasWriteIntent("List cancelled orders"));
    }

    @Test
    void capabilityQuestionsDoNotNavigateToOperationalWorkflows() {
        for (String question : new String[]{
                "Can AI change prices?",
                "Can the assistant recommend wines?",
                "Does AI read supplier invoices?",
                "Can the AI answer stock questions?",
                "AI会自动改价吗",
                "AI能推荐红酒吗",
                "AI能识别供应商发票吗"
        }) {
            assertNull(WorkflowRouteRouter.maybeOverride(question), question);
        }
    }

    @Test
    void ignoresBlankQuestions() {
        assertNull(WorkflowRouteRouter.maybeOverride(null));
        assertNull(WorkflowRouteRouter.maybeOverride("   "));
    }

    @Test
    void liveRankingAndSlowMovingQuestionsOutrankWineSpiritAndGroceryNavigation() {
        for (String question : new String[]{
                "昨天哪款红酒最畅销？", "昨天最畅销的威士忌是什么？",
                "昨天最畅销的苹果酒是什么？", "昨天哪款啤酒最受欢迎？",
                "Which wines have been slow-moving recently?",
                "What was the top-selling beer yesterday?"
        }) {
            assertNull(WorkflowRouteRouter.maybeOverride(question), question);
        }
    }

    @Test
    void revenueGroundedPurchasingAdviceRoutesToReplenishmentWithoutOpeningHistoryReports() {
        assertRoute("根据最近一周的营业额情况，给我一些采购的建议", "/stock/replenishment");
        assertRoute("根据上周的营业额情况，给我一些采购的建议", "/stock/replenishment");
        assertRoute("参考上周营业额给我点补货方面的建议", "/stock/replenishment");
        assertRoute("帮我看看该怎么备货", "/stock/replenishment");
        assertRoute("进货有什么建议", "/stock/replenishment");
        assertRoute("How should we restock?", "/stock/replenishment");
        assertRoute("Give me purchasing advice based on last week's revenue", "/stock/replenishment");
        assertRoute("Based on last week's revenue, give me some replenishment suggestions", "/stock/replenishment");

        for (String question : new String[]{
                "上周采购建议带来了多少营业额",
                "上个月采购建议带来的销售额是多少",
                "How much revenue did last week's purchasing advice bring?",
                "上周采购记录是什么",
                "How much did we spend on purchases last month?",
                "What did we spend on replenishment last week?",
                "根据上周营业额给我采购建议，并显示上周采购记录",
                "根据上周营业额给我采购建议，同时列出采购成本",
                "怎么查看上周的采购订单历史",
                "Give me purchasing advice based on last week's revenue and show last week's purchase history"
        }) {
            assertNull(WorkflowRouteRouter.maybeOverride(question), question);
        }
    }

    @Test
    void purchaseOrderCountBypassesOrderNavigation() {
        assertNull(WorkflowRouteRouter.maybeOverride("目前有多少条订购单？"));
        assertNull(WorkflowRouteRouter.maybeOverride("How many purchase orders are there?"));
    }

    private static void assertRoute(String question, String route) {
        WorkflowRouteRouter.Override override = WorkflowRouteRouter.maybeOverride(question);
        assertEquals("navigate", override.intent());
        assertEquals(route, override.route());
    }
}
