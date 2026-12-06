package com.dafywinf.order;

import com.dafywinf.order.app.InventoryEventsListener;
import com.dafywinf.order.app.OrderApplicationService;
import com.dafywinf.order.app.OutboxPublisher;
import com.dafywinf.order.domain.Order;
import com.dafywinf.order.domain.OrderRepository;
import com.dafywinf.order.domain.OrderStatus;
import com.dafywinf.order.events.Events;
import com.dafywinf.order.idempotency.ProcessedEventRepository;
import com.dafywinf.order.outbox.OutboxMessage;
import com.dafywinf.order.outbox.OutboxRepository;
import io.qameta.allure.Description;
import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import io.qameta.allure.Story;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Epic("Order Management")
@Feature("Order Placement Business Logic")
@SpringBootTest
@DirtiesContext
class PlaceOrderTest implements SharedContainers {

    @MockitoBean
    OutboxPublisher outboxPublisher;

    @Autowired OrderApplicationService    service;
    @Autowired InventoryEventsListener   inventoryListener;
    @Autowired OrderRepository           orderRepo;
    @Autowired OutboxRepository          outboxRepo;
    @Autowired ProcessedEventRepository  processedRepo;
    @Autowired ObjectMapper              mapper;

    @BeforeEach
    void resetDatabase() {
        orderRepo.deleteAll();
        outboxRepo.deleteAll();
        processedRepo.deleteAll();
    }

    @Test
    @Story("Place order successfully")
    @Description("Validates that placing a draft order with lines transitions it to PLACED status and creates a pending OrderPlaced outbox event.")
    void whenOrderWithLinesIsPlaced_orderIsPlacedAndOrderPlacedOutboxMessageIsCreated() {
        String orderId = service.createDraft();
        service.addLine(orderId, "SKU-A", 2);
        service.addLine(orderId, "SKU-B", 1);

        service.placeOrder(orderId);

        Order order = orderRepo.findById(orderId).orElseThrow();
        assertThat(order.getStatus()).isEqualTo(OrderStatus.PLACED);

        List<OutboxMessage> messages = outboxRepo.findAll();
        assertThat(messages).hasSize(1);
        assertThat(messages.get(0).getType()).isEqualTo("OrderPlaced");
        assertThat(messages.get(0).getStatus()).isEqualTo("PENDING");
        assertThat(messages.get(0).getAggregateId()).isEqualTo(orderId);
    }

    @Test
    @Story("Confirm order on stock reserved")
    @Description("Validates that receiving a StockReserved inventory event transitions a placed order to CONFIRMED status and records the event for idempotency.")
    void whenStockIsReserved_orderIsConfirmed() throws Exception {
        String orderId = service.createDraft();
        service.addLine(orderId, "SKU-A", 2);
        service.placeOrder(orderId);
        outboxRepo.deleteAll();

        var eventId = UUID.randomUUID().toString();
        var evt = new Events.StockReserved(eventId, Instant.now(), orderId, UUID.randomUUID().toString());
        inventoryListener.onInventoryEvent(inventoryRecord("StockReserved", orderId, mapper.writeValueAsString(evt)));

        Order order = orderRepo.findById(orderId).orElseThrow();
        assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(processedRepo.existsById(eventId)).isTrue();
    }

    @Test
    @Story("Reject order on stock reservation failed")
    @Description("Validates that receiving a StockReservationFailed inventory event transitions a placed order to REJECTED status.")
    void whenStockReservationFails_orderIsRejected() throws Exception {
        String orderId = service.createDraft();
        service.addLine(orderId, "SKU-A", 99);
        service.placeOrder(orderId);
        outboxRepo.deleteAll();

        var eventId = UUID.randomUUID().toString();
        var evt = new Events.StockReservationFailed(eventId, Instant.now(), orderId,
                "insufficient stock for sku=SKU-A", "INSUFFICIENT_STOCK", "SKU-A", UUID.randomUUID().toString());
        inventoryListener.onInventoryEvent(inventoryRecord("StockReservationFailed", orderId, mapper.writeValueAsString(evt)));

        Order order = orderRepo.findById(orderId).orElseThrow();
        assertThat(order.getStatus()).isEqualTo(OrderStatus.REJECTED);
        assertThat(order.getReasonCode()).isEqualTo("INSUFFICIENT_STOCK");
        assertThat(order.getRejectedSku()).isEqualTo("SKU-A");
        assertThat(processedRepo.existsById(eventId)).isTrue();
    }

    @Test
    @Story("A rejected order shows why")
    @Description("A StockReservationFailed from an inventory-service that predates T15 (no reasonCode or sku) still rejects the order, with neither set.")
    void aFailureWithoutReasonCodeStillRejects() throws Exception {
        String orderId = service.createDraft();
        service.addLine(orderId, "SKU-A", 99);
        service.placeOrder(orderId);

        var payload = """
                {"eventId":"%s","occurredAt":"2026-12-06T10:00:00Z","orderId":"%s","reason":"insufficient stock for sku=SKU-A"}
                """.formatted(UUID.randomUUID(), orderId);
        inventoryListener.onInventoryEvent(inventoryRecord("StockReservationFailed", orderId, payload));

        Order order = orderRepo.findById(orderId).orElseThrow();
        assertThat(order.getStatus()).isEqualTo(OrderStatus.REJECTED);
        assertThat(order.getReasonCode()).isNull();
        assertThat(order.getRejectedSku()).isNull();
    }

    @Test
    @Story("Idempotent inventory event processing")
    @Description("Validates that if the same inventory event is delivered more than once, the order state transition only happens once.")
    void whenSameInventoryEventArrivesMoreThanOnce_onlyFirstDeliveryIsProcessed() throws Exception {
        String orderId = service.createDraft();
        service.addLine(orderId, "SKU-A", 2);
        service.placeOrder(orderId);

        var eventId = UUID.randomUUID().toString();
        var evt = new Events.StockReserved(eventId, Instant.now(), orderId, UUID.randomUUID().toString());
        String payload = mapper.writeValueAsString(evt);

        inventoryListener.onInventoryEvent(inventoryRecord("StockReserved", orderId, payload));
        inventoryListener.onInventoryEvent(inventoryRecord("StockReserved", orderId, payload));

        Order order = orderRepo.findById(orderId).orElseThrow();
        assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(processedRepo.count()).isEqualTo(1);
    }

    private ConsumerRecord<String, String> inventoryRecord(String type, String orderId, String payload) {
        ConsumerRecord<String, String> record = new ConsumerRecord<>("inventory.v1", 0, 0L, orderId, payload);
        record.headers().add("type", type.getBytes(StandardCharsets.UTF_8));
        return record;
    }
}
