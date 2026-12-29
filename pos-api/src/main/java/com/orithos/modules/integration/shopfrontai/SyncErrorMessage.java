package com.orithos.modules.integration.shopfrontai;

import java.util.regex.Pattern;

/**
 * Turns technical deploy/restart failures into a message store staff can act on.
 *
 * <p>The same outage is reported at several boundaries (the crawler HTTP
 * gateway, crawler job errors stored by the sync coordinator, and values
 * already persisted in the connection row), so the classification lives in
 * one place.</p>
 */
final class SyncErrorMessage {
    private static final Pattern TECHNICAL_TRANSIENT_FAILURE = Pattern.compile(
            "(?i)(?:"
                    + "orithos\\s+(?:api|pos api|mapping api)?\\s*(?:failed|returned)"
                    + "\\s*\\(?\\s*(?:http\\s*)?5\\d\\d"
                    + "|orithos\\s+connection\\s+failed"
                    + "|orithos\\s+returned\\s+http\\s*5\\d\\d"
                    + "|returned\\s+http\\s*5\\d\\d"
                    + "|return\\s+5\\d\\d"
                    + "|bad\\s+gateway"
                    + "|gateway\\s+time-?out"
                    + "|upstream\\s+(?:connect|request)\\s+(?:error|timeout|timed out)"
                    + "|service\\s+is\\s+(?:temporarily\\s+)?unavailable"
                    + "|backend\\s+service\\s+is\\s+unavailable"
                    + "|failed\\s+to\\s+fetch"
                    + "|networkerror"
                    + "|load\\s+failed"
                    + ")");

    private SyncErrorMessage() {}

    static boolean isTechnicalTransientFailure(String message) {
        return message != null && TECHNICAL_TRANSIENT_FAILURE.matcher(message).find();
    }

    static String friendly(String message) {
        if (isTechnicalTransientFailure(message)) {
            return HttpShopfrontCrawlerGateway.SERVICE_UPDATING_MESSAGE;
        }
        return message;
    }
}
