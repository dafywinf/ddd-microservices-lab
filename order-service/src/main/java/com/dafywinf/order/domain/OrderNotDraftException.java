package com.dafywinf.order.domain;

/** Lines were added to, or the placing of, an order that isn't DRAFT. The API maps it to 409 {@code ORDER_NOT_DRAFT}. */
public class OrderNotDraftException extends RuntimeException {

    private final String orderId;
    private final OrderStatus status;

    public OrderNotDraftException(String orderId, OrderStatus status, String action) {
        super("can't " + action + " order " + orderId + ": it is " + status + ", not DRAFT");
        this.orderId = orderId;
        this.status = status;
    }

    public String getOrderId() {
        return orderId;
    }

    public OrderStatus getStatus() {
        return status;
    }
}
