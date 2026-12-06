package com.dafywinf.order.api;

import com.dafywinf.order.domain.EmptyOrderException;
import com.dafywinf.order.domain.InvalidQuantityException;
import com.dafywinf.order.domain.OrderNotDraftException;
import com.dafywinf.order.domain.OrderNotFoundException;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * The error contract (docs/atdd/design.md, "Error contract"): every refusal is RFC 9457 problem details
 * ({@code application/problem+json}) with a stable {@code code}. Clients assert the status and {@code code}, never
 * the {@code detail} text.
 *
 * <table>
 *   <tr><th>Case</th><th>Status</th><th>{@code code}</th></tr>
 *   <tr><td>Malformed body, quantity &le; 0, paging outside its range, any other framework 400</td><td>400</td>
 *       <td>{@code VALIDATION_FAILED}</td></tr>
 *   <tr><td>Unknown order</td><td>404</td><td>{@code ORDER_NOT_FOUND}</td></tr>
 *   <tr><td>Add lines to, or place, an order that isn't DRAFT</td><td>409</td><td>{@code ORDER_NOT_DRAFT}</td></tr>
 *   <tr><td>Place an empty order</td><td>422</td><td>{@code ORDER_EMPTY}</td></tr>
 * </table>
 *
 * Extending {@link ResponseEntityExceptionHandler} turns Spring MVC's own errors (unreadable body, type mismatch,
 * {@code ResponseStatusException}) into problem details too; {@link #handleExceptionInternal} adds the code to the 400s.
 */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    static final String CODE = "code";
    static final String VALIDATION_FAILED = "VALIDATION_FAILED";

    @ExceptionHandler(OrderNotFoundException.class)
    ResponseEntity<Object> orderNotFound(OrderNotFoundException e, WebRequest request) {
        return problem(e, HttpStatus.NOT_FOUND, "Order not found", "ORDER_NOT_FOUND", request);
    }

    @ExceptionHandler(OrderNotDraftException.class)
    ResponseEntity<Object> orderNotDraft(OrderNotDraftException e, WebRequest request) {
        return problem(e, HttpStatus.CONFLICT, "Order is not a draft", "ORDER_NOT_DRAFT", request);
    }

    @ExceptionHandler(EmptyOrderException.class)
    ResponseEntity<Object> emptyOrder(EmptyOrderException e, WebRequest request) {
        return problem(e, HttpStatus.UNPROCESSABLE_CONTENT, "Order is empty", "ORDER_EMPTY", request);
    }

    @ExceptionHandler(InvalidQuantityException.class)
    ResponseEntity<Object> invalidQuantity(InvalidQuantityException e, WebRequest request) {
        return problem(e, HttpStatus.BAD_REQUEST, "Validation failed", VALIDATION_FAILED, request);
    }

    /**
     * Every framework 400 (unreadable body, bad parameter, {@code ResponseStatusException}) gets the validation code.
     * The superclass builds some bodies itself (it's passed null for a {@code ResponseStatusException}), so the code is
     * added to the response it returns.
     */
    @Override
    protected @Nullable ResponseEntity<Object> handleExceptionInternal(Exception ex, @Nullable Object body,
            HttpHeaders headers, HttpStatusCode statusCode, WebRequest request) {
        var response = super.handleExceptionInternal(ex, body, headers, statusCode, request);
        if (response != null && response.getStatusCode().value() == HttpStatus.BAD_REQUEST.value()
                && response.getBody() instanceof ProblemDetail problem
                && (problem.getProperties() == null || !problem.getProperties().containsKey(CODE))) {
            problem.setProperty(CODE, VALIDATION_FAILED);
        }
        return response;
    }

    private ResponseEntity<Object> problem(RuntimeException e, HttpStatus status, String title, String code,
                                           WebRequest request) {
        var problem = ProblemDetail.forStatusAndDetail(status, e.getMessage());
        problem.setTitle(title);
        problem.setProperty(CODE, code);
        return handleExceptionInternal(e, problem, new HttpHeaders(), status, request);
    }
}
