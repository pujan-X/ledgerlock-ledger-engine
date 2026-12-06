package com.ledgerlock.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

@ConfigurationProperties(prefix = "ledgerlock.security.cors")
public record CorsProperties(List<String> allowedOrigins) {

    public CorsProperties {
        if (allowedOrigins == null) {
            allowedOrigins = List.of();
        }
        for (String origin : allowedOrigins) {
            if (origin != null && origin.trim().contains("*")) {
                throw new IllegalStateException("Wildcard CORS origins ('*') are forbidden");
            }
        }
    }
}
