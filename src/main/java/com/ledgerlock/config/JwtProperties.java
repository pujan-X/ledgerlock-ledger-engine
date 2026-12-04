package com.ledgerlock.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "ledgerlock.security.jwt")
public record JwtProperties(
        String secret,
        long accessExpirationMs,
        long refreshExpirationMs
) {
    public JwtProperties {
        if (accessExpirationMs <= 0) {
            accessExpirationMs = 900_000L; // 15 minutes
        }
        if (refreshExpirationMs <= 0) {
            refreshExpirationMs = 604_800_000L; // 7 days
        }
    }
}
