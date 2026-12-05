package com.dafywinf.inventory.api;

import com.dafywinf.inventory.domain.SkuNotFoundException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Maps domain exceptions to RFC 9457 problem details with a stable {@code code} (see the "Error contract" decision in
 * docs/atdd/design.md). Clients assert the status and {@code code}, never the {@code detail} text.
 *
 * <p>Deliberately doesn't extend {@code ResponseEntityExceptionHandler} yet: that would also change the existing
 * framework error responses (for example GET /inventory's 400s), which is a separate change.
 */
@RestControllerAdvice
public class ApiExceptionHandler {

    static final String CODE = "code";

    @ExceptionHandler(SkuNotFoundException.class)
    ResponseEntity<ProblemDetail> skuNotFound(SkuNotFoundException e) {
        var problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
        problem.setTitle("SKU not found");
        problem.setProperty(CODE, "SKU_NOT_FOUND");
        problem.setProperty("sku", e.getSku());
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(problem);
    }
}
