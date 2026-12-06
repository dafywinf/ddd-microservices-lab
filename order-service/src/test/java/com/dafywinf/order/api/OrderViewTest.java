package com.dafywinf.order.api;

import com.dafywinf.order.app.OrderApplicationService;
import com.dafywinf.order.domain.Order;
import com.dafywinf.order.domain.OrderRepository;
import io.qameta.allure.Description;
import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import io.qameta.allure.Story;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.Optional;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** GET /orders/{id}: the JSON clients read, including why a rejected order was refused (T15). Web layer only. */
@Epic("Order Management")
@Feature("Order State Machine")
class OrderViewTest {

    private final OrderRepository repo = mock(OrderRepository.class);
    private final MockMvc mvc = MockMvcBuilders
            .standaloneSetup(new OrderController(mock(OrderApplicationService.class), repo))
            .setControllerAdvice(new ApiExceptionHandler())
            .build();

    @Test
    @Story("A rejected order shows why")
    @Description("A REJECTED order returns reasonCode and rejectedSku, the field names the acceptance specs read.")
    void aRejectedOrderShowsItsReasonCodeAndRejectedSku() throws Exception {
        var order = Order.draft();
        order.addLine("SKU-A", 1);
        order.addLine("SKU-B", 5);
        order.place();
        order.reject("INSUFFICIENT_STOCK", "SKU-B");
        when(repo.findById(order.getId())).thenReturn(Optional.of(order));

        mvc.perform(get("/orders/" + order.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(order.getId()))
                .andExpect(jsonPath("$.status").value("REJECTED"))
                .andExpect(jsonPath("$.reasonCode").value("INSUFFICIENT_STOCK"))
                .andExpect(jsonPath("$.rejectedSku").value("SKU-B"));
    }

    @Test
    @Story("A placed order is confirmed when stock is reserved")
    @Description("An order that wasn't rejected has no reasonCode or rejectedSku values.")
    void anOrderThatWasNotRejectedHasNoReason() throws Exception {
        var order = Order.draft();
        order.addLine("SKU-A", 1);
        order.place();
        order.confirm();
        when(repo.findById(order.getId())).thenReturn(Optional.of(order));

        mvc.perform(get("/orders/" + order.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.reasonCode").doesNotExist())
                .andExpect(jsonPath("$.rejectedSku").doesNotExist());
    }
}
