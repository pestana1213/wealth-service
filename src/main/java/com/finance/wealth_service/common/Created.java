package com.finance.wealth_service.common;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.function.Function;

/** A created record, and whether this request made it or repeated an earlier create with the same id. */
public record Created<T>(T value, boolean isNew) {

    public static <T> Created<T> made(T value) {
        return new Created<>(value, true);
    }

    public static <T> Created<T> repeated(T value) {
        return new Created<>(value, false);
    }

    public <R> ResponseEntity<R> respond(Function<T, R> body) {
        return ResponseEntity.status(isNew ? HttpStatus.CREATED : HttpStatus.OK).body(body.apply(value));
    }
}
