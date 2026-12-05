package com.dafywinf.inventory;

import com.dafywinf.inventory.app.InventoryApplicationService;
import com.dafywinf.inventory.app.OutboxPublisher;
import com.dafywinf.inventory.domain.StockItem;
import com.dafywinf.inventory.domain.StockItemRepository;
import com.dafywinf.inventory.events.Events;
import com.dafywinf.inventory.idempotency.ProcessedEventRepository;
import com.dafywinf.inventory.outbox.OutboxMessage;
import com.dafywinf.inventory.outbox.OutboxRepository;
import io.qameta.allure.Description;
import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import io.qameta.allure.Story;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@Epic("Inventory Management")
@Feature("Order Placement Business Logic")
@SpringBootTest
@DirtiesContext
class HandleOrderPlacedTest implements SharedContainers {

    @MockitoBean
    OutboxPublisher outboxPublisher;

    @Autowired InventoryApplicationService service;
    @Autowired StockItemRepository          stockRepo;
    @Autowired OutboxRepository             outboxRepo;
    @Autowired ProcessedEventRepository     processedRepo;

    @BeforeEach
    void resetDatabase() {
        stockRepo.deleteAll();
        outboxRepo.deleteAll();
        processedRepo.deleteAll();
    }

    @Test
    @Story("Reserve stock successfully")
    @Description("Validates that an order with fully available SKUs successfully deducts stock, increments reserved count, and creates a pending outbox event.")
    void whenAllItemsAreInStock_stockIsReservedAndStockReservedOutboxMessageIsCreated() throws Exception {
        stockRepo.saveAll(List.of(
                new StockItem("SKU-A", 10),
                new StockItem("SKU-B", 5)
        ));

        Events.OrderPlaced event = orderPlaced("evt-happy", "order-1",
                new Events.OrderPlaced.LineItem("SKU-A", 3),
                new Events.OrderPlaced.LineItem("SKU-B", 2));

        service.handleOrderPlaced(event);

        StockItem skuA = stockRepo.findById("SKU-A").orElseThrow();
        assertThat(skuA.getAvailable()).isEqualTo(7);
        assertThat(skuA.getReserved()).isEqualTo(3);

        StockItem skuB = stockRepo.findById("SKU-B").orElseThrow();
        assertThat(skuB.getAvailable()).isEqualTo(3);
        assertThat(skuB.getReserved()).isEqualTo(2);

        List<OutboxMessage> messages = outboxRepo.findAll();
        assertThat(messages).hasSize(1);
        assertThat(messages.get(0).getType()).isEqualTo("StockReserved");
        assertThat(messages.get(0).getStatus()).isEqualTo("PENDING");
        assertThat(messages.get(0).getAggregateId()).isEqualTo("order-1");

        assertThat(processedRepo.existsById("evt-happy")).isTrue();
    }

    @Test
    @Story("Reject order due to insufficient stock")
    @Description("Validates all-or-nothing semantics: if one item in the order lacks stock, the entire transaction is rejected and no partial stock is written.")
    void whenOneItemHasInsufficientStock_noStockIsWrittenAndStockReservationFailedOutboxMessageIsCreated() throws Exception {
        stockRepo.saveAll(List.of(
                new StockItem("SKU-A", 10),
                new StockItem("SKU-B", 1)
        ));

        Events.OrderPlaced event = orderPlaced("evt-short", "order-2",
                new Events.OrderPlaced.LineItem("SKU-A", 3),
                new Events.OrderPlaced.LineItem("SKU-B", 5));

        service.handleOrderPlaced(event);

        StockItem skuA = stockRepo.findById("SKU-A").orElseThrow();
        assertThat(skuA.getAvailable()).isEqualTo(10);
        assertThat(skuA.getReserved()).isEqualTo(0);

        StockItem skuB = stockRepo.findById("SKU-B").orElseThrow();
        assertThat(skuB.getAvailable()).isEqualTo(1);
        assertThat(skuB.getReserved()).isEqualTo(0);

        List<OutboxMessage> messages = outboxRepo.findAll();
        assertThat(messages).hasSize(1);
        assertThat(messages.get(0).getType()).isEqualTo("StockReservationFailed");
        assertThat(messages.get(0).getStatus()).isEqualTo("PENDING");

        assertThat(processedRepo.existsById("evt-short")).isTrue();
    }

    @Test
    @Story("Reject order due to unknown SKU")
    @Description("Validates that requesting a non-existent product fails the reservation entirely.")
    void whenSkuDoesNotExist_stockReservationFailedOutboxMessageIsCreated() throws Exception {
        stockRepo.save(new StockItem("SKU-A", 10));

        Events.OrderPlaced event = orderPlaced("evt-unknown", "order-3",
                new Events.OrderPlaced.LineItem("GHOST-SKU", 1));

        service.handleOrderPlaced(event);

        List<OutboxMessage> messages = outboxRepo.findAll();
        assertThat(messages).hasSize(1);
        assertThat(messages.get(0).getType()).isEqualTo("StockReservationFailed");
        assertThat(stockRepo.findById("SKU-A").orElseThrow().getAvailable()).isEqualTo(10);
    }

    @Test
    @Story("Idempotent event processing")
    @Description("Validates that if Kafka delivers the exact same event multiple times, the business logic only executes exactly once.")
    void whenSameEventArrivesMoreThanOnce_onlyTheFirstDeliveryIsProcessed() throws Exception {
        stockRepo.save(new StockItem("SKU-A", 10));

        Events.OrderPlaced event = orderPlaced("evt-dup", "order-4",
                new Events.OrderPlaced.LineItem("SKU-A", 3));

        service.handleOrderPlaced(event);
        service.handleOrderPlaced(event);

        StockItem skuA = stockRepo.findById("SKU-A").orElseThrow();
        assertThat(skuA.getAvailable()).isEqualTo(7);
        assertThat(skuA.getReserved()).isEqualTo(3);

        assertThat(outboxRepo.count()).isEqualTo(1);
    }

    private static Events.OrderPlaced orderPlaced(
            String eventId, String orderId, Events.OrderPlaced.LineItem... items) {
        return new Events.OrderPlaced(eventId, Instant.now(), orderId, List.of(items));
    }
}