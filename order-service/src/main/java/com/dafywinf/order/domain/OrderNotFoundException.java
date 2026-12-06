package com.dafywinf.order.domain;

/** No order has this ID. The API maps it to 404 {@code ORDER_NOT_FOUND}. */
public class OrderNotFoundException extends RuntimeException {

    private final String orderId;

    public OrderNotFoundException(String orderId) {
        super("no order with id=" + orderId);
        this.orderId = orderId;
    }

    public String getOrderId() {
        return orderId;
    }
}
