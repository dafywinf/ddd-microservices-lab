package com.dafywinf.order.domain;

/** An order with no lines was placed. The API maps it to 422 {@code ORDER_EMPTY}. */
public class EmptyOrderException extends RuntimeException {

    private final String orderId;

    public EmptyOrderException(String orderId) {
        super("order " + orderId + " has no lines, so it can't be placed");
        this.orderId = orderId;
    }

    public String getOrderId() {
        return orderId;
    }
}
