package com.dafywinf.order.events;

import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import io.qameta.allure.Story;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Reading inventory-service's replies from {@code inventory.v1}: the fields T15 and #46 added, and replies from an
 * older inventory-service that doesn't send them. No Spring.
 */
@Epic("Order Management")
@Feature("Kafka Event Pipeline")
class EventsTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    @Story("A rejected order shows why")
    void stockReservationFailedIsReadWithItsReasonCodeSkuAndCausationId() {
        var evt = JSON.readValue("""
                {"eventId":"e2","occurredAt":"2026-12-06T10:00:00Z","orderId":"o1",
                 "reason":"insufficient stock for sku=SKU-B","reasonCode":"INSUFFICIENT_STOCK","sku":"SKU-B",
                 "causationId":"placed-1"}
                """, Events.StockReservationFailed.class);

        assertThat(evt.reason()).isEqualTo("insufficient stock for sku=SKU-B");
        assertThat(evt.reasonCode()).isEqualTo("INSUFFICIENT_STOCK");
        assertThat(evt.sku()).isEqualTo("SKU-B");
        assertThat(evt.causationId()).isEqualTo("placed-1");
    }

    @Test
    @Story("A rejected order shows why")
    void aReplyWithoutTheNewerFieldsIsStillRead() {
        var failed = JSON.readValue("""
                {"eventId":"e2","occurredAt":"2026-12-06T10:00:00Z","orderId":"o1","reason":"unknown sku=SKU-Z"}
                """, Events.StockReservationFailed.class);
        var reserved = JSON.readValue("""
                {"eventId":"e3","occurredAt":"2026-12-06T10:00:00Z","orderId":"o1"}
                """, Events.StockReserved.class);

        assertThat(failed.orderId()).isEqualTo("o1");
        assertThat(failed.reasonCode()).isNull();
        assertThat(failed.sku()).isNull();
        assertThat(reserved.orderId()).isEqualTo("o1");
        assertThat(reserved.causationId()).isNull();
    }
}
