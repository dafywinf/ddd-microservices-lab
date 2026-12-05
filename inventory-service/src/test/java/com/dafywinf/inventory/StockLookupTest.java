package com.dafywinf.inventory;

import com.dafywinf.inventory.app.InventoryApplicationService;
import com.dafywinf.inventory.app.OutboxPublisher;
import com.dafywinf.inventory.domain.StockItemRepository;
import com.dafywinf.inventory.events.Events;
import io.qameta.allure.Description;
import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import io.qameta.allure.Step;
import io.qameta.allure.Story;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Epic("Inventory Management")
@Feature("Stock Queries")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DirtiesContext
class StockLookupTest implements SharedContainers {

    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @MockitoBean
    OutboxPublisher outboxPublisher;

    @LocalServerPort
    int port;

    @Autowired InventoryApplicationService service;
    @Autowired StockItemRepository          stockRepo;

    @BeforeEach
    void resetDatabase() {
        stockRepo.deleteAll();
    }

    @Test
    @Story("Look Up Stock By SKU")
    @Description("A seeded SKU looked up by itself returns 200 with its SKU, available and reserved stock.")
    void seededSkuCanBeLookedUp() {
        seed("SKU-A", 10);

        var item = lookUpFound("SKU-A");

        assertThat(item.path("sku").asString()).isEqualTo("SKU-A");
        assertThat(item.path("available").asInt()).isEqualTo(10);
        assertThat(item.path("reserved").asInt()).isZero();
    }

    @Test
    @Story("Lookup Shows Reserved Stock")
    @Description("After an OrderPlaced reserves 2 of 10, the lookup shows 8 available and 2 reserved.")
    void lookupShowsReservedStock() throws Exception {
        seed("SKU-A", 10);
        reserve("SKU-A", 2);

        var item = lookUpFound("SKU-A");

        assertThat(item.path("available").asInt()).isEqualTo(8);
        assertThat(item.path("reserved").asInt()).isEqualTo(2);
    }

    @Test
    @Story("Unknown SKU Not Found")
    @Description("An unknown SKU is a 404 application/problem+json with code SKU_NOT_FOUND.")
    void unknownSkuIsNotFound() {
        var response = send("/inventory/SKU-Z");

        assertThat(response.statusCode()).isEqualTo(404);
        assertThat(response.headers().firstValue("Content-Type")).hasValueSatisfying(
                type -> assertThat(type).startsWith("application/problem+json"));
        assertThat(MAPPER.readTree(response.body()).path("code").asString()).isEqualTo("SKU_NOT_FOUND");
    }

    // --- Allure Step Helpers ---

    @Step("Seed {sku} with {available} available")
    private void seed(String sku, int available) {
        service.seed(sku, available);
    }

    @Step("Reserve {quantity} of {sku} through an OrderPlaced event")
    private void reserve(String sku, int quantity) throws Exception {
        service.handleOrderPlaced(new Events.OrderPlaced(UUID.randomUUID().toString(), Instant.now(), "order-1",
                List.of(new Events.OrderPlaced.LineItem(sku, quantity))));
    }

    @Step("GET /inventory/{sku} and assert HTTP 200")
    private JsonNode lookUpFound(String sku) {
        var response = send("/inventory/" + sku);
        assertThat(response.statusCode()).as("Expected HTTP 200 looking up %s", sku).isEqualTo(200);
        return MAPPER.readTree(response.body());
    }

    private HttpResponse<String> send(String path) {
        var uri = URI.create("http://localhost:" + port + path);
        try {
            return HTTP.send(HttpRequest.newBuilder(uri).GET().build(), HttpResponse.BodyHandlers.ofString());
        } catch (Exception e) {
            throw new AssertionError("HTTP call to " + uri + " failed: " + e.getMessage(), e);
        }
    }
}
