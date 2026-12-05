package com.dafywinf.inventory.api;

import com.dafywinf.inventory.app.InventoryApplicationService;
import com.dafywinf.inventory.domain.StockItem;
import com.dafywinf.inventory.domain.StockItemRepository;
import io.qameta.allure.Description;
import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import io.qameta.allure.Story;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.Optional;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Web layer only: the controller and its advice over a mocked repository. No Spring context, no containers. */
@Epic("Inventory Management")
@Feature("Stock Queries")
class ApiExceptionHandlerTest {

    private final StockItemRepository stock = mock(StockItemRepository.class);
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        var controller = new InventoryController(mock(InventoryApplicationService.class), stock);
        mvc = MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(new ApiExceptionHandler()).build();
    }

    @Test
    @Story("Unknown SKU Not Found")
    @Description("An unknown SKU is a 404 application/problem+json with code SKU_NOT_FOUND.")
    void unknownSkuIsProblemDetailWithCode() throws Exception {
        when(stock.findById("SKU-Z")).thenReturn(Optional.empty());

        mvc.perform(get("/inventory/SKU-Z"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.code").value("SKU_NOT_FOUND"))
                .andExpect(jsonPath("$.sku").value("SKU-Z"));
    }

    @Test
    @Story("Look Up Stock By SKU")
    @Description("A known SKU is a 200 with sku, available and reserved.")
    void knownSkuReturnsItsLevels() throws Exception {
        when(stock.findById("SKU-A")).thenReturn(Optional.of(new StockItem("SKU-A", 10)));

        mvc.perform(get("/inventory/SKU-A"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.sku").value("SKU-A"))
                .andExpect(jsonPath("$.available").value(10))
                .andExpect(jsonPath("$.reserved").value(0));
    }
}
