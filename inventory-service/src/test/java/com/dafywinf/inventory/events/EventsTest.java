package com.dafywinf.inventory.events;

import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import io.qameta.allure.Story;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The wire format of inventory-service's replies on {@code inventory.v1}: the JSON field names consumers read. No
 * Spring: the records serialised as the outbox serialises them. Every existing field stays (T15, #46).
 */
@Epic("Inventory Management")
@Feature("Kafka Event Pipeline")
class EventsTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Instant AT = Instant.parse("2026-12-06T10:00:00Z");

    @Test
    @Story("A reply names the placement it answers")
    void stockReservedCarriesTheCausationIdAndEveryEarlierField() {
        var json = JSON.readTree(JSON.writeValueAsString(new Events.StockReserved("e1", AT, "o1", "placed-1")));

        assertThat(json.propertyNames()).containsExactlyInAnyOrder("eventId", "occurredAt", "orderId", "causationId");
        assertThat(json.path("causationId").asString()).isEqualTo("placed-1");
    }

    @Test
    @Story("A rejected order shows why")
    void stockReservationFailedCarriesTheReasonCodeSkuAndCausationIdAndKeepsTheFreeTextReason() {
        var json = JSON.readTree(JSON.writeValueAsString(new Events.StockReservationFailed("e2", AT, "o1",
                "insufficient stock for sku=SKU-B", "INSUFFICIENT_STOCK", "SKU-B", "placed-1")));

        assertThat(json.propertyNames()).containsExactlyInAnyOrder(
                "eventId", "occurredAt", "orderId", "reason", "reasonCode", "sku", "causationId");
        assertThat(json.path("reason").asString()).isEqualTo("insufficient stock for sku=SKU-B");
        assertThat(json.path("reasonCode").asString()).isEqualTo("INSUFFICIENT_STOCK");
        assertThat(json.path("sku").asString()).isEqualTo("SKU-B");
        assertThat(json.path("causationId").asString()).isEqualTo("placed-1");
    }
}
