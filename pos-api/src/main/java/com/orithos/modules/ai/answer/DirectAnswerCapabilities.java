package com.orithos.modules.ai.answer;

/** Registered read-only answers that are not backed by a report-template SQL handler. */
public final class DirectAnswerCapabilities {
    public static final String STORE_FORECAST = "forecast_store_sales";
    public static final String COMPETITOR_PRICE = "competitor_price_lookup";

    private DirectAnswerCapabilities() {}

    public static boolean isDirect(String intent) {
        return STORE_FORECAST.equals(intent) || COMPETITOR_PRICE.equals(intent);
    }

    /**
     * Evidence kind is deliberately different from a ledger fact. Forecast
     * values are model estimates; competitor prices are dated external
     * observations, not Orithos ledger rows.
     */
    public static String answerKind(String intent) {
        if (STORE_FORECAST.equals(intent)) return "forecast";
        if (COMPETITOR_PRICE.equals(intent)) return "external_observation";
        return null;
    }
}
