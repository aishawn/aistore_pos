package com.orithos.modules.integration.shopfrontai;

/** A safe, bounded error from the Shopfront crawler service. */
public class ShopfrontCrawlerException extends RuntimeException {
    private final int status;

    public ShopfrontCrawlerException(int status, String message) {
        super(message);
        this.status = status;
    }

    public int status() {
        return status;
    }

    public boolean unauthorized() {
        return status == 401 || status == 403;
    }
}
