package com.dafywinf.inventory.events;

import java.time.Instant;
import java.util.List;

public final class Events {
    private Events() {}

    public record OrderPlaced(String eventId, Instant occurredAt, String orderId, List<LineItem> items) {
        public record LineItem(String sku, int quantity) {}
    }

    /** {@code causationId}: the {@code eventId} of the {@code OrderPlaced} this answers (#46). */
    public record StockReserved(String eventId, Instant occurredAt, String orderId, String causationId) {}

    /**
     * {@code reason}: free text, kept for compatibility. {@code reasonCode}: {@code INSUFFICIENT_STOCK},
     * {@code UNKNOWN_SKU} or {@code INVALID_QUANTITY}; {@code sku}: the line that failed (T15). {@code causationId}: the
     * {@code eventId} of the {@code OrderPlaced} this answers (#46).
     */
    public record StockReservationFailed(String eventId, Instant occurredAt, String orderId, String reason,
                                         String reasonCode, String sku, String causationId) {}
}
