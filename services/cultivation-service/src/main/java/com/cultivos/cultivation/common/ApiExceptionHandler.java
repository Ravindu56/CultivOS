package com.cultivos.cultivation.common;

import com.fasterxml.jackson.databind.JsonMappingException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.validation.FieldError;
import org.springframework.validation.method.ParameterValidationResult;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.time.Instant;
import java.util.stream.Collectors;

@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);
    private static final String INVALID = "Some values are not valid";

    @ExceptionHandler(InvalidInputException.class)
    ResponseEntity<ApiError> invalidInput(InvalidInputException e) {
        return body(ApiError.of(400, INVALID, new ApiError.FieldError(e.getField(), e.getMessage())));
    }

    @ExceptionHandler(NotFoundException.class)
    ResponseEntity<ApiError> notFound(NotFoundException e) {
        return body(ApiError.of(404, e.getMessage()));
    }

    @ExceptionHandler(ConflictException.class)
    ResponseEntity<ApiError> conflict(ConflictException e) {
        return body(ApiError.of(409, e.getMessage()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ApiError> invalidBody(MethodArgumentNotValidException e) {
        return body(new ApiError(400, INVALID, e.getBindingResult().getFieldErrors().stream()
                .map(error -> new ApiError.FieldError(error.getField(), error.getDefaultMessage()))
                .toList(), Instant.now()));
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    ResponseEntity<ApiError> invalidParameters(HandlerMethodValidationException e) {
        return body(new ApiError(400, INVALID, e.getParameterValidationResults().stream()
                .flatMap(result -> result.getResolvableErrors().stream()
                        .map(error -> new ApiError.FieldError(inputName(result, error), error.getDefaultMessage())))
                .toList(), Instant.now()));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ApiError> unreadableBody(HttpMessageNotReadableException e) {
        if (e.getCause() instanceof JsonMappingException cause && !cause.getPath().isEmpty()) {
            String field = cause.getPath().stream()
                    .map(step -> step.getFieldName() == null ? "[" + step.getIndex() + "]" : "." + step.getFieldName())
                    .collect(Collectors.joining()).replaceFirst("^\\.", "");
            return body(ApiError.of(400, INVALID, new ApiError.FieldError(field, "This value cannot be read")));
        }
        return body(ApiError.of(400, "The request body is not valid JSON"));
    }

    /** An ID in the path that is not a UUID cannot exist, so it is a 404. In a query it is a mistake. */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<ApiError> wrongType(MethodArgumentTypeMismatchException e) {
        if (e.getParameter().hasParameterAnnotation(PathVariable.class)) {
            return notFound(new NotFoundException());
        }
        return body(ApiError.of(400, INVALID, new ApiError.FieldError(e.getName(), "This value is not valid")));
    }

    @ExceptionHandler(ServiceUnavailableException.class)
    ResponseEntity<ApiError> otherServiceDown(ServiceUnavailableException e) {
        log.warn("Another service did not answer: {}", e.getMessage());
        return body(ApiError.of(503, "The service is unavailable. Try again"));
    }

    @ExceptionHandler({CannotCreateTransactionException.class, DataAccessResourceFailureException.class})
    ResponseEntity<ApiError> databaseDown(RuntimeException e) {
        log.error("The database is unavailable", e);
        return body(ApiError.of(503, "The service is unavailable. Try again"));
    }

    /** Spring Security turns these into 401 and 403. */
    @ExceptionHandler({AccessDeniedException.class, AuthenticationException.class})
    void security(RuntimeException e) {
        throw e;
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ApiError> other(Exception e) {
        if (e instanceof ErrorResponse response && response.getStatusCode().is4xxClientError()) {
            HttpStatus status = HttpStatus.valueOf(response.getStatusCode().value());
            return ResponseEntity.status(status).headers(response.getHeaders())
                    .body(ApiError.of(status.value(), status.getReasonPhrase()));
        }
        log.error("Request failed", e);
        return body(ApiError.of(500, "Something went wrong. Try again"));
    }

    /** For an item in a list this is the position, then the input: {@code [0].season}. */
    private static String inputName(ParameterValidationResult result, MessageSourceResolvable error) {
        String name = result.getContainerIndex() == null
                ? result.getMethodParameter().getParameterName() : "[" + result.getContainerIndex() + "]";
        return error instanceof FieldError input ? name + "." + input.getField() : name;
    }

    private static ResponseEntity<ApiError> body(ApiError error) {
        return ResponseEntity.status(error.status()).body(error);
    }
}
