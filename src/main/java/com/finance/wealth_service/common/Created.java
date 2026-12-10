package com.finance.wealth_service.common;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.function.Function;

/**
 * What a create returned: the record, and whether this request made it or repeated
 * an earlier create with the same id (see {@link RepeatedCreate}).
 */
public record Created<T>(T value, boolean isNew) {

    public static <T> Created<T> made(T value) {
        return new Created<>(value, true);
    }

    public static <T> Created<T> repeated(T value) {
        return new Created<>(value, false);
    }

    /** 201 for a new record, 200 for a repeat, with the record as the body. */
    public <R> ResponseEntity<R> respond(Function<T, R> body) {
        return ResponseEntity.status(isNew ? HttpStatus.CREATED : HttpStatus.OK).body(body.apply(value));
    }
}
