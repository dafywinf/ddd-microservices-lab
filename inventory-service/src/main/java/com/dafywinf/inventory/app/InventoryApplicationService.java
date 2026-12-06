package com.dafywinf.inventory.app;

import com.dafywinf.inventory.domain.ReservationFailedException;
import com.dafywinf.inventory.domain.StockItem;
import com.dafywinf.inventory.domain.StockItemRepository;
import com.dafywinf.inventory.events.Events;
import com.dafywinf.inventory.idempotency.ProcessedEvent;
import com.dafywinf.inventory.idempotency.ProcessedEventRepository;
import com.dafywinf.inventory.outbox.OutboxMessage;
import com.dafywinf.inventory.outbox.OutboxRepository;
import tools.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class InventoryApplicationService {

    private final StockItemRepository stock;
    private final ProcessedEventRepository processed;
    private final OutboxRepository outbox;
    private final ObjectMapper mapper;
    private final String inventoryTopic;

    public InventoryApplicationService(
            StockItemRepository stock,
            ProcessedEventRepository processed,
            OutboxRepository outbox,
            ObjectMapper mapper,
            @Value("${app.topics.inventory}") String inventoryTopic
    ) {
        this.stock = stock;
        this.processed = processed;
        this.outbox = outbox;
        this.mapper = mapper;
        this.inventoryTopic = inventoryTopic;
    }

    public void seed(String sku, int available) {
        stock.save(new StockItem(sku, available));
    }

    /**
     * Processes an OrderPlaced event inside a single MongoDB transaction.
     * All three writes — idempotency mark, stock reservations, and outbox message —
     * either commit together or roll back together.
     *
     * Domain failures (ReservationFailedException: unknown SKU, insufficient stock,
     * invalid quantity) are caught inside the transaction so a StockReservationFailed
     * outbox message, with its reasonCode and sku, is committed instead; no stock
     * changes are written because saveAll() is never reached. Any other exception
     * rolls the whole transaction back, so the event is redelivered.
     */
    @Transactional
    public void handleOrderPlaced(Events.OrderPlaced evt) throws Exception {
        if (processed.existsById(evt.eventId())) return;
        processed.save(new ProcessedEvent(evt.eventId()));

        // Every reply names the OrderPlaced it answers (causationId), so a reader can tell it from a reply to another delivery
        try {
            reserveAll(evt.items());
            var ok = new Events.StockReserved(UUID.randomUUID().toString(), Instant.now(), evt.orderId(), evt.eventId());
            outbox.save(new OutboxMessage(evt.orderId(), inventoryTopic, "StockReserved", mapper.writeValueAsString(ok)));
        } catch (ReservationFailedException e) {
            var fail = new Events.StockReservationFailed(UUID.randomUUID().toString(), Instant.now(), evt.orderId(),
                    e.getMessage(), e.getReasonCode().name(), e.getSku(), evt.eventId());
            outbox.save(new OutboxMessage(evt.orderId(), inventoryTopic, "StockReservationFailed", mapper.writeValueAsString(fail)));
        }
    }

    // Applies all reservations in-memory first, then persists in one batch.
    // If any item is unknown or has insufficient stock, throws before any write occurs.
    private void reserveAll(List<Events.OrderPlaced.LineItem> items) {
        List<String> skus = items.stream().map(Events.OrderPlaced.LineItem::sku).toList();
        // findAllById refuses a null id; a line without a SKU is an unknown SKU, answered like any other failure
        if (skus.contains(null)) throw ReservationFailedException.unknownSku(null);
        Map<String, StockItem> stockMap = stock.findAllById(skus).stream()
                .collect(Collectors.toMap(StockItem::getSku, item -> item));

        for (var li : items) {
            StockItem item = stockMap.get(li.sku());
            if (item == null) throw ReservationFailedException.unknownSku(li.sku());
            item.reserve(li.quantity());
        }

        stock.saveAll(stockMap.values());
    }
}
