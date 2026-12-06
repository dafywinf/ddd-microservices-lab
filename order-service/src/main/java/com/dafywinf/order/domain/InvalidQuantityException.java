package com.dafywinf.order.domain;

/** A line's quantity isn't positive. The API maps it to 400 {@code VALIDATION_FAILED}. */
public class InvalidQuantityException extends RuntimeException {

    public InvalidQuantityException(int quantity) {
        super("quantity must be > 0, was " + quantity);
    }
}
