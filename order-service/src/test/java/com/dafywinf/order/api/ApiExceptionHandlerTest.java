package com.dafywinf.order.api;

import com.dafywinf.order.app.OrderApplicationService;
import com.dafywinf.order.domain.EmptyOrderException;
import com.dafywinf.order.domain.InvalidQuantityException;
import com.dafywinf.order.domain.OrderNotDraftException;
import com.dafywinf.order.domain.OrderNotFoundException;
import com.dafywinf.order.domain.OrderRepository;
import com.dafywinf.order.domain.OrderStatus;
import io.qameta.allure.Description;
import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import io.qameta.allure.Step;
import io.qameta.allure.Story;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.Optional;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The error contract's mapping (design: "Error contract"): each refusal is {@code application/problem+json} with its
 * status and {@code code}. Web layer only: the controller and its advice over mocks, no Spring context or containers.
 */
@Epic("Order Management")
@Feature("Error Contract")
class ApiExceptionHandlerTest {

    private final OrderApplicationService service = mock(OrderApplicationService.class);
    private final OrderRepository repo = mock(OrderRepository.class);
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new OrderController(service, repo))
                .setControllerAdvice(new ApiExceptionHandler())
                .build();
    }

    @Test
    @Story("Placing an empty order is refused")
    @Description("EmptyOrderException is 422 with code ORDER_EMPTY.")
    void anEmptyOrderIs422OrderEmpty() throws Exception {
        doThrow(new EmptyOrderException("o1")).when(service).placeOrder("o1");

        expectProblem(mvc.perform(post("/orders/o1/place")), 422, "ORDER_EMPTY");
    }

    @Test
    @Story("Lines can't be added to a placed order")
    @Description("OrderNotDraftException is 409 with code ORDER_NOT_DRAFT, for adding a line and for placing again.")
    void anOrderThatIsNotADraftIs409OrderNotDraft() throws Exception {
        doThrow(new OrderNotDraftException("o1", OrderStatus.PLACED, "add lines to"))
                .when(service).addLine("o1", "SKU-B", 1);
        doThrow(new OrderNotDraftException("o1", OrderStatus.PLACED, "place")).when(service).placeOrder("o1");

        expectProblem(mvc.perform(addLine("o1", "{\"sku\":\"SKU-B\",\"quantity\":1}")), 409, "ORDER_NOT_DRAFT");
        expectProblem(mvc.perform(post("/orders/o1/place")), 409, "ORDER_NOT_DRAFT");
    }

    @Test
    @Story("An unknown order is not found")
    @Description("An unknown order is 404 with code ORDER_NOT_FOUND, whether looked up, added to or placed.")
    void anUnknownOrderIs404OrderNotFound() throws Exception {
        when(repo.findById("o9")).thenReturn(Optional.empty());
        doThrow(new OrderNotFoundException("o9")).when(service).addLine("o9", "SKU-A", 1);
        doThrow(new OrderNotFoundException("o9")).when(service).placeOrder("o9");

        expectProblem(mvc.perform(get("/orders/o9")), 404, "ORDER_NOT_FOUND");
        expectProblem(mvc.perform(addLine("o9", "{\"sku\":\"SKU-A\",\"quantity\":1}")), 404, "ORDER_NOT_FOUND");
        expectProblem(mvc.perform(post("/orders/o9/place")), 404, "ORDER_NOT_FOUND");
    }

    @Test
    @Story("An invalid line is refused")
    @Description("A quantity that isn't positive is 400 with code VALIDATION_FAILED.")
    void aQuantityThatIsNotPositiveIs400ValidationFailed() throws Exception {
        doThrow(new InvalidQuantityException(0)).when(service).addLine("o1", "SKU-A", 0);

        expectProblem(mvc.perform(addLine("o1", "{\"sku\":\"SKU-A\",\"quantity\":0}")), 400, "VALIDATION_FAILED");
    }

    @Test
    @Story("An invalid line is refused")
    @Description("A body that isn't JSON, or has a quantity that isn't a number, is 400 with code VALIDATION_FAILED.")
    void aMalformedBodyIs400ValidationFailed() throws Exception {
        expectProblem(mvc.perform(addLine("o1", "{not json")), 400, "VALIDATION_FAILED");
        expectProblem(mvc.perform(addLine("o1", "{\"sku\":\"SKU-A\",\"quantity\":\"lots\"}")), 400, "VALIDATION_FAILED");
    }

    @Test
    @Story("Invalid paging rejected")
    @Description("A page or size outside its range, or one that isn't a number, is 400 with code VALIDATION_FAILED.")
    void invalidPagingIs400ValidationFailed() throws Exception {
        expectProblem(mvc.perform(get("/orders?page=-1")), 400, "VALIDATION_FAILED");
        expectProblem(mvc.perform(get("/orders?size=101")), 400, "VALIDATION_FAILED");
        expectProblem(mvc.perform(get("/orders?size=ten")), 400, "VALIDATION_FAILED");
    }

    private static org.springframework.test.web.servlet.RequestBuilder addLine(String orderId, String json) {
        return post("/orders/" + orderId + "/lines").contentType(MediaType.APPLICATION_JSON).content(json);
    }

    @Step("Expect {status} application/problem+json with code {code}")
    private static void expectProblem(ResultActions result, int status, String code) throws Exception {
        result.andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(status))
                .andExpect(jsonPath("$.code").value(code));
    }
}
