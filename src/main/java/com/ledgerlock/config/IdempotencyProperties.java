package com.ledgerlock.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "ledgerlock.idempotency")
public record IdempotencyProperties(long ttlHours) {

    public IdempotencyProperties {
        if (ttlHours <= 0) {
            ttlHours = 24L;
        }
    }
}
