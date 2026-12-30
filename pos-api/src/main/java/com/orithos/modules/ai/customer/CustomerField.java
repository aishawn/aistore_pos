package com.orithos.modules.ai.customer;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/** Customer master-data fields the read-only chat directory may show. */
public enum CustomerField {
    NAME("姓名", "Name"),
    FIRST_NAME("名", "First name"),
    LAST_NAME("姓", "Last name"),
    PHONE("手机 / 电话", "Phone / mobile"),
    EMAIL("邮箱", "Email"),
    ADDRESS("地址", "Address"),
    FAX("传真", "Fax"),
    WEBSITE("网站", "Website"),
    TWITTER("Twitter / X", "Twitter / X"),
    FACEBOOK("Facebook", "Facebook"),
    COMPANY("公司", "Company"),
    BUSINESS_NUMBER("ABN / 商业编号", "ABN / business number"),
    BIRTHDAY("生日", "Birthday"),
    GENDER("性别", "Gender"),
    CODE("客户编号", "Customer code"),
    CUSTOMER_GROUP("客户分组", "Customer group"),
    PRICE_LIST("价目表", "Price list"),
    LOYALTY_ENABLED("启用积分", "Loyalty enabled"),
    LOYALTY_RATE("积分率", "Loyalty rate"),
    LOYALTY_POINTS("积分", "Loyalty points"),
    ACCOUNT_LIMIT("信用额度", "Account limit"),
    CURRENT_OWING("当前欠款", "Current owing"),
    ALLOW_MARKETING_EMAILS("营销邮件", "Marketing email"),
    OVERRIDE_CUSTOMER_GROUP("覆盖分组设置", "Override group settings"),
    DISABLE_PROMOTIONS("停用促销", "Promotions disabled"),
    REQUIRE_ORDER_REFERENCE("要求订单参考", "Require order reference"),
    INVOICE_MESSAGE("发票留言", "Invoice message"),
    COMMENTS("备注", "Notes"),
    CREATED_AT("创建时间", "Created"),
    UPDATED_AT("更新时间", "Updated"),
    ORDER_COUNT("购买笔数", "Completed sales"),
    TOTAL_SPENT("销售额（不含退款）", "Sales amount (excl. refunds)"),
    LAST_PURCHASE("最近购买日期", "Last purchase"),
    /**
     * A derived projection over {@link #PHONE}: only the masked last four
     * digits are shown. It is never selected by a full-profile request.
     */
    PHONE_LAST4("手机号后四位", "Phone last 4");

    public static final Set<CustomerField> CONTACT_FIELDS = Collections.unmodifiableSet(
            EnumSet.of(PHONE, EMAIL, ADDRESS, FAX, WEBSITE, TWITTER, FACEBOOK));

    private final String labelZh;
    private final String labelEn;

    CustomerField(String labelZh, String labelEn) {
        this.labelZh = labelZh;
        this.labelEn = labelEn;
    }

    public String label(boolean chinese) {
        return chinese ? labelZh : labelEn;
    }

    public boolean contactDetail() {
        return CONTACT_FIELDS.contains(this);
    }

    public static EnumSet<CustomerField> allFields() {
        return EnumSet.range(NAME, LAST_PURCHASE);
    }
}
