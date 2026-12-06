package com.dafywinf.inventory.domain;

/** Why a reservation failed: the {@code reasonCode} of {@code StockReservationFailed} (design: "Error contract"). */
public enum ReservationFailureReason {
    /** The SKU has less available stock than the line asks for. */
    INSUFFICIENT_STOCK,
    /** No stock item exists for the SKU. */
    UNKNOWN_SKU,
    /** The line's quantity isn't positive. order-service never sends one, so only a malformed event gets here. */
    INVALID_QUANTITY
}
