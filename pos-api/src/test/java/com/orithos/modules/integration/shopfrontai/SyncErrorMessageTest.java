package com.orithos.modules.integration.shopfrontai;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class SyncErrorMessageTest {
    private static final String FRIENDLY = HttpShopfrontCrawlerGateway.SERVICE_UPDATING_MESSAGE;

    @Test
    void crawlerJobErrorWrappingAProxyOutageBecomesFriendly() {
        String jobError = "Orithos API failed (500): {\"code\":50000,\"message\":"
                + "\"Shopfront crawler returned HTTP 502.\",\"data\":null}";
        assertEquals(FRIENDLY, SyncErrorMessage.friendly(jobError));
    }

    @Test
    void crawlerCannotReachOrithosDuringDeployBecomesFriendly() {
        assertEquals(FRIENDLY, SyncErrorMessage.friendly("Orithos API failed (502): <html>Bad Gateway</html>"));
        assertEquals(FRIENDLY, SyncErrorMessage.friendly("Orithos connection failed: ConnectError('refused')"));
        assertEquals(FRIENDLY, SyncErrorMessage.friendly("Shopfront crawler returned HTTP 503."));
    }

    @Test
    void genuineBusinessFailuresKeepTheirDetail() {
        assertEquals("Orithos API failed (401): invalid token",
                SyncErrorMessage.friendly("Orithos API failed (401): invalid token"));
        assertEquals("Shopfront sync ended with status failed.",
                SyncErrorMessage.friendly("Shopfront sync ended with status failed."));
        assertNull(SyncErrorMessage.friendly(null));
    }
}
