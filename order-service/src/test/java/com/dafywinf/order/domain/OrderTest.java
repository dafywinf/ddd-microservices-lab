package com.dafywinf.order.domain;

import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import io.qameta.allure.Story;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The Order state machine, without Spring: DRAFT → PLACED → CONFIRMED or REJECTED.
 * <p>
 * Refusals the API reports use domain exceptions (T14): {@link OrderNotDraftException}, {@link EmptyOrderException}
 * and {@link InvalidQuantityException}. Confirming or rejecting from the wrong state is an {@code IllegalStateException}:
 * only the Kafka listener does that. A rejection stores inventory-service's reason code and the refused SKU (T15).
 */
@Epic("Order Management")
@Feature("Order State Machine")
class OrderTest {

    @Nested
    class Draft {

        @Test
        @Story("New order is a draft")
        void aNewOrderIsAnEmptyDraftWithAnIdAndCreationTime() {
            var order = Order.draft();

            assertThat(order.getStatus()).isEqualTo(OrderStatus.DRAFT);
            assertThat(order.getLines()).isEmpty();
            assertThat(order.getId()).isNotBlank();
            assertThat(order.getCreatedAt()).isNotNull();
        }

        @Test
        @Story("Lines are added to a draft")
        void linesAreAddedInOrder() {
            var order = Order.draft();

            order.addLine("SKU-A", 2);
            order.addLine("SKU-B", 1);

            assertThat(order.getLines()).containsExactly(new OrderLine("SKU-A", 2), new OrderLine("SKU-B", 1));
        }

        @Test
        @Story("Quantity must be positive")
        void aLineWithZeroQuantityIsRefused() {
            var order = Order.draft();

            assertThatThrownBy(() -> order.addLine("SKU-A", 0)).isInstanceOf(InvalidQuantityException.class);
            assertThat(order.getLines()).isEmpty();
        }

        @Test
        @Story("Quantity must be positive")
        void aLineWithNegativeQuantityIsRefused() {
            var order = Order.draft();

            assertThatThrownBy(() -> order.addLine("SKU-A", -1)).isInstanceOf(InvalidQuantityException.class);
            assertThat(order.getLines()).isEmpty();
        }

        @Test
        @Story("Lines can't be changed from outside")
        void theLinesReturnedAreACopy() {
            var order = Order.draft();
            order.addLine("SKU-A", 1);

            assertThatThrownBy(() -> order.getLines().add(new OrderLine("SKU-B", 1)))
                    .isInstanceOf(UnsupportedOperationException.class);
            assertThat(order.getLines()).hasSize(1);
        }

        @Test
        @Story("A draft with lines can be placed")
        void aDraftWithLinesIsPlaced() {
            var order = draftWithOneLine();

            order.place();

            assertThat(order.getStatus()).isEqualTo(OrderStatus.PLACED);
        }

        @Test
        @Story("An empty order can't be placed")
        void anEmptyDraftCannotBePlaced() {
            var order = Order.draft();

            assertThatThrownBy(order::place).isInstanceOf(EmptyOrderException.class);
            assertThat(order.getStatus()).isEqualTo(OrderStatus.DRAFT);
        }

        @Test
        @Story("Only a placed order can be confirmed")
        void aDraftCannotBeConfirmed() {
            var order = draftWithOneLine();

            assertThatThrownBy(order::confirm).isInstanceOf(IllegalStateException.class);
            assertThat(order.getStatus()).isEqualTo(OrderStatus.DRAFT);
        }

        @Test
        @Story("Only a placed order can be rejected")
        void aDraftCannotBeRejected() {
            var order = draftWithOneLine();

            assertThatThrownBy(() -> order.reject("INSUFFICIENT_STOCK", "SKU-A")).isInstanceOf(IllegalStateException.class);
            assertThat(order.getStatus()).isEqualTo(OrderStatus.DRAFT);
        }
    }

    @Nested
    class Placed {

        @Test
        @Story("Lines only on a draft")
        void linesCannotBeAddedToAPlacedOrder() {
            var order = placedOrder();

            assertThatThrownBy(() -> order.addLine("SKU-B", 1)).isInstanceOf(OrderNotDraftException.class);
            assertThat(order.getLines()).hasSize(1);
        }

        @Test
        @Story("Only a draft can be placed")
        void aPlacedOrderCannotBePlacedAgain() {
            var order = placedOrder();

            assertThatThrownBy(order::place).isInstanceOf(OrderNotDraftException.class);
            assertThat(order.getStatus()).isEqualTo(OrderStatus.PLACED);
        }

        @Test
        @Story("A placed order is confirmed")
        void aPlacedOrderIsConfirmed() {
            var order = placedOrder();

            order.confirm();

            assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        }

        @Test
        @Story("A placed order is rejected")
        void aPlacedOrderIsRejected() {
            var order = placedOrder();

            order.reject("INSUFFICIENT_STOCK", "SKU-A");

            assertThat(order.getStatus()).isEqualTo(OrderStatus.REJECTED);
            assertThat(order.getReasonCode()).isEqualTo("INSUFFICIENT_STOCK");
            assertThat(order.getRejectedSku()).isEqualTo("SKU-A");
        }
    }

    @Nested
    class Confirmed {

        @Test
        @Story("A confirmed order is final")
        void aConfirmedOrderCannotBeConfirmedAgainRejectedPlacedOrChanged() {
            var order = placedOrder();
            order.confirm();

            assertThatThrownBy(order::confirm).isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(() -> order.reject("UNKNOWN_SKU", "SKU-B")).isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(order::place).isInstanceOf(OrderNotDraftException.class);
            assertThatThrownBy(() -> order.addLine("SKU-B", 1)).isInstanceOf(OrderNotDraftException.class);
            assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        }
    }

    @Nested
    class Rejected {

        @Test
        @Story("A rejected order is final")
        void aRejectedOrderCannotBeRejectedAgainConfirmedPlacedOrChanged() {
            var order = placedOrder();
            order.reject("INSUFFICIENT_STOCK", "SKU-A");

            assertThatThrownBy(() -> order.reject("UNKNOWN_SKU", "SKU-B")).isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(order::confirm).isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(order::place).isInstanceOf(OrderNotDraftException.class);
            assertThatThrownBy(() -> order.addLine("SKU-B", 1)).isInstanceOf(OrderNotDraftException.class);
            assertThat(order.getStatus()).isEqualTo(OrderStatus.REJECTED);
            assertThat(order.getReasonCode()).isEqualTo("INSUFFICIENT_STOCK");
            assertThat(order.getRejectedSku()).isEqualTo("SKU-A");
        }
    }

    private static Order draftWithOneLine() {
        var order = Order.draft();
        order.addLine("SKU-A", 2);
        return order;
    }

    private static Order placedOrder() {
        var order = draftWithOneLine();
        order.place();
        return order;
    }
}
