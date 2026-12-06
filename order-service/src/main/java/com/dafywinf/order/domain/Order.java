package com.dafywinf.order.domain;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Document("orders")
public class Order {

    @Id
    private String id;

    private OrderStatus status;

    private Instant createdAt;

    private List<OrderLine> lines = new ArrayList<>();

    /** Why inventory-service refused the order, for example INSUFFICIENT_STOCK; set when REJECTED (T15). */
    private String reasonCode;

    /** The SKU of the line that was refused; set when REJECTED (T15). */
    private String rejectedSku;

    protected Order() {}

    public static Order draft() {
        Order o = new Order();
        o.id = UUID.randomUUID().toString();
        o.status = OrderStatus.DRAFT;
        o.createdAt = Instant.now();
        return o;
    }

    public void addLine(String sku, int quantity) {
        if (status != OrderStatus.DRAFT) throw new OrderNotDraftException(id, status, "add lines to");
        if (quantity <= 0) throw new InvalidQuantityException(quantity);
        lines.add(new OrderLine(sku, quantity));
    }

    public void place() {
        if (status != OrderStatus.DRAFT) throw new OrderNotDraftException(id, status, "place");
        if (lines.isEmpty()) throw new EmptyOrderException(id);
        status = OrderStatus.PLACED;
    }

    public void confirm() {
        if (status != OrderStatus.PLACED) throw new IllegalStateException("only PLACED orders can be confirmed");
        status = OrderStatus.CONFIRMED;
    }

    /**
     * {@code reasonCode} and {@code rejectedSku} come from inventory-service's {@code StockReservationFailed}; either may
     * be null if the sender doesn't provide it.
     */
    public void reject(String reasonCode, String rejectedSku) {
        if (status != OrderStatus.PLACED) throw new IllegalStateException("only PLACED orders can be rejected");
        status = OrderStatus.REJECTED;
        this.reasonCode = reasonCode;
        this.rejectedSku = rejectedSku;
    }

    public String getId() { return id; }
    public OrderStatus getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
    public List<OrderLine> getLines() { return List.copyOf(lines); }
    public String getReasonCode() { return reasonCode; }
    public String getRejectedSku() { return rejectedSku; }
}
