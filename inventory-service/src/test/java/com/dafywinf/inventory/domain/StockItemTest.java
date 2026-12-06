package com.dafywinf.inventory.domain;

import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import io.qameta.allure.Story;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * StockItem.reserve, without Spring. A refusal is a {@link ReservationFailedException} with its reason code and SKU,
 * which the StockReservationFailed reply carries (T15).
 */
@Epic("Inventory Management")
@Feature("Stock Reservation Rules")
class StockItemTest {

    @Test
    @Story("New stock has nothing reserved")
    void newStockIsAllAvailable() {
        var item = new StockItem("SKU-A", 10);

        assertThat(item.getSku()).isEqualTo("SKU-A");
        assertThat(item.getAvailable()).isEqualTo(10);
        assertThat(item.getReserved()).isZero();
    }

    @Test
    @Story("Reserving moves stock from available to reserved")
    void reservingMovesQuantityFromAvailableToReserved() {
        var item = new StockItem("SKU-A", 10);

        item.reserve(3);

        assertThat(item.getAvailable()).isEqualTo(7);
        assertThat(item.getReserved()).isEqualTo(3);
    }

    @Test
    @Story("Reserving moves stock from available to reserved")
    void reservationsAccumulate() {
        var item = new StockItem("SKU-A", 10);

        item.reserve(3);
        item.reserve(4);

        assertThat(item.getAvailable()).isEqualTo(3);
        assertThat(item.getReserved()).isEqualTo(7);
    }

    @Test
    @Story("Exactly the available stock can be reserved")
    void allAvailableStockCanBeReserved() {
        var item = new StockItem("SKU-A", 5);

        item.reserve(5);

        assertThat(item.getAvailable()).isZero();
        assertThat(item.getReserved()).isEqualTo(5);
    }

    @Test
    @Story("Insufficient stock is refused")
    void reservingMoreThanAvailableIsRefusedAndChangesNothing() {
        var item = new StockItem("SKU-A", 5);

        assertThatThrownBy(() -> item.reserve(6)).isInstanceOfSatisfying(ReservationFailedException.class,
                e -> refused(e, ReservationFailureReason.INSUFFICIENT_STOCK));
        assertThat(item.getAvailable()).isEqualTo(5);
        assertThat(item.getReserved()).isZero();
    }

    @Test
    @Story("Insufficient stock is refused")
    void anEarlierReservationReducesWhatCanBeReserved() {
        var item = new StockItem("SKU-A", 5);
        item.reserve(4);

        assertThatThrownBy(() -> item.reserve(2)).isInstanceOfSatisfying(ReservationFailedException.class,
                e -> refused(e, ReservationFailureReason.INSUFFICIENT_STOCK));
        assertThat(item.getAvailable()).isEqualTo(1);
        assertThat(item.getReserved()).isEqualTo(4);
    }

    @Test
    @Story("Quantity must be positive")
    void reservingZeroIsRefusedAndChangesNothing() {
        var item = new StockItem("SKU-A", 5);

        assertThatThrownBy(() -> item.reserve(0)).isInstanceOfSatisfying(ReservationFailedException.class,
                e -> refused(e, ReservationFailureReason.INVALID_QUANTITY));
        assertThat(item.getAvailable()).isEqualTo(5);
        assertThat(item.getReserved()).isZero();
    }

    @Test
    @Story("Quantity must be positive")
    void reservingANegativeQuantityIsRefusedAndChangesNothing() {
        var item = new StockItem("SKU-A", 5);

        assertThatThrownBy(() -> item.reserve(-1)).isInstanceOfSatisfying(ReservationFailedException.class,
                e -> refused(e, ReservationFailureReason.INVALID_QUANTITY));
        assertThat(item.getAvailable()).isEqualTo(5);
        assertThat(item.getReserved()).isZero();
    }

    /** A refusal names its reason code and the SKU, for the StockReservationFailed reply (T15). */
    private static void refused(ReservationFailedException e, ReservationFailureReason reasonCode) {
        assertThat(e.getReasonCode()).isEqualTo(reasonCode);
        assertThat(e.getSku()).isEqualTo("SKU-A");
    }
}
