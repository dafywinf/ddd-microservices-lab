package com.dafywinf.inventory.domain;

/**
 * A line of an order can't be reserved. Reservation catches it inside its transaction and answers with
 * {@code StockReservationFailed}, carrying {@link #getReasonCode()} and {@link #getSku()}; the message is the
 * free-text {@code reason}.
 */
public class ReservationFailedException extends RuntimeException {

    private final ReservationFailureReason reasonCode;
    private final String sku;

    public ReservationFailedException(ReservationFailureReason reasonCode, String sku, String message) {
        super(message);
        this.reasonCode = reasonCode;
        this.sku = sku;
    }

    public static ReservationFailedException unknownSku(String sku) {
        return new ReservationFailedException(ReservationFailureReason.UNKNOWN_SKU, sku, "unknown sku=" + sku);
    }

    public ReservationFailureReason getReasonCode() {
        return reasonCode;
    }

    public String getSku() {
        return sku;
    }
}
