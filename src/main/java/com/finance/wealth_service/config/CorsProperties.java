package com.finance.wealth_service.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/**
 * Origins allowed to call the API from a browser. Empty means CORS is off.
 * An unset environment variable binds as a single blank entry, so blanks are dropped.
 */
@ConfigurationProperties("wealth.cors")
record CorsProperties(List<String> allowedOrigins) {
    CorsProperties {
        allowedOrigins = allowedOrigins == null ? List.of() : allowedOrigins.stream()
                .map(String::trim)
                .filter(o -> !o.isEmpty())
                .toList();
    }
}
