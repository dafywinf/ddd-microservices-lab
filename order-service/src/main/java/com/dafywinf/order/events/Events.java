package com.dafywinf.order.events;

import java.time.Instant;
import java.util.List;

public final class Events {
    private Events() {}

    public record OrderPlaced(String eventId, Instant occurredAt, String orderId, List<LineItem> items) {
        public record LineItem(String sku, int quantity) {}
    }

    /** {@code causationId}: the {@code eventId} of the {@code OrderPlaced} this answers (#46); null from older senders. */
    public record StockReserved(String eventId, Instant occurredAt, String orderId, String causationId) {}

    /**
     * {@code reason}: free text. {@code reasonCode} ({@code INSUFFICIENT_STOCK}, {@code UNKNOWN_SKU}, ...) and
     * {@code sku}: why and on which line it failed (T15). {@code causationId}: as for {@link StockReserved}. The three
     * newer fields are null from an inventory-service that doesn't send them yet.
     */
    public record StockReservationFailed(String eventId, Instant occurredAt, String orderId, String reason,
                                         String reasonCode, String sku, String causationId) {}
}
