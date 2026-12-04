package com.ledgerlock.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "ledgerlock.admin.seed")
public record AdminSeedProperties(
        String email,
        String password,
        String fullName
) {
}
