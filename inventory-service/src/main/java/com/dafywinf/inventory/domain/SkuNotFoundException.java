package com.dafywinf.inventory.domain;

/** No stock item exists for the SKU. The API maps it to 404 with code {@code SKU_NOT_FOUND}. */
public class SkuNotFoundException extends RuntimeException {

    private final String sku;

    public SkuNotFoundException(String sku) {
        super("no stock item for sku=" + sku);
        this.sku = sku;
    }

    public String getSku() {
        return sku;
    }
}
