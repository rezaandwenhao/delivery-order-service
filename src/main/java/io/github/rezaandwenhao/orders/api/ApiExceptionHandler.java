package io.github.rezaandwenhao.orders.api;

import io.github.rezaandwenhao.orders.service.OrderException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.apache.tomcat.util.http.InvalidParameterException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/** Turns every failure into {"error": "..."}. The parent class handles Spring's own exceptions. */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler
    ResponseEntity<Object> orderFailed(OrderException ex) {
        HttpStatus status =
                switch (ex.reason()) {
                    case NOT_FOUND -> HttpStatus.NOT_FOUND;
                    case ALREADY_TAKEN -> HttpStatus.CONFLICT;
                    case NO_ROUTE -> HttpStatus.UNPROCESSABLE_CONTENT;
                    case DISTANCE_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
                };
        return error(status, new HttpHeaders(), ex.getMessage());
    }

    /** Tomcat cannot read the parameters, for example page=%zz. It also chooses the status. */
    @ExceptionHandler
    ResponseEntity<Object> unreadableParameters(InvalidParameterException ex) {
        return error(
                HttpStatusCode.valueOf(ex.getErrorCode()),
                new HttpHeaders(),
                "Request parameters cannot be read");
    }

    @ExceptionHandler
    ResponseEntity<Object> unexpected(Exception ex) {
        log.error("Unexpected failure", ex);
        return error(HttpStatus.INTERNAL_SERVER_ERROR, new HttpHeaders(), "Internal server error");
    }

    /** A number is outside its limits. Spring's own message does not say which one. */
    @Override
    protected ResponseEntity<Object> handleHandlerMethodValidationException(
            HandlerMethodValidationException ex,
            HttpHeaders headers,
            HttpStatusCode status,
            WebRequest request) {
        List<String> problems = new ArrayList<>();
        for (var result : ex.getParameterValidationResults()) {
            String name = result.getMethodParameter().getParameterName();
            result.getResolvableErrors()
                    .forEach(error -> problems.add(name + " " + error.getDefaultMessage()));
        }
        return error(status, headers, String.join(", ", problems));
    }

    /** A field in the body breaks its rule. Spring's own message does not say which one. */
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex,
            HttpHeaders headers,
            HttpStatusCode status,
            WebRequest request) {
        List<String> problems = new ArrayList<>();
        ex.getFieldErrors()
                .forEach(error -> problems.add(error.getField() + " " + error.getDefaultMessage()));
        return error(status, headers, String.join(", ", problems));
    }

    /**
     * Called by the parent class for Spring's own exceptions, such as unreadable JSON or an unknown
     * path.
     */
    @Override
    protected ResponseEntity<Object> createResponseEntity(
            Object body, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        String message = body instanceof ProblemDetail problem ? problem.getDetail() : null;
        return error(status, headers, message != null ? message : "Request failed");
    }

    private static ResponseEntity<Object> error(
            HttpStatusCode status, HttpHeaders headers, String message) {
        return ResponseEntity.status(status)
                .headers(headers)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("error", message));
    }
}
