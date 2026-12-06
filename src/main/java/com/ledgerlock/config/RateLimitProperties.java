package com.ledgerlock.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "ledgerlock.rate-limit")
public record RateLimitProperties(
        long loginPerIpPerMinute,
        long loginPerEmailPerMinute,
        long moneyMovementPerUserPerMinute,
        long apiPerIpPerMinute,
        int maxFailedLoginAttempts,
        long lockoutMinutes
) {
    public RateLimitProperties {
        if (loginPerIpPerMinute <= 0) {
            loginPerIpPerMinute = 5L;
        }
        if (loginPerEmailPerMinute <= 0) {
            loginPerEmailPerMinute = 5L;
        }
        if (moneyMovementPerUserPerMinute <= 0) {
            moneyMovementPerUserPerMinute = 30L;
        }
        if (apiPerIpPerMinute <= 0) {
            apiPerIpPerMinute = 120L;
        }
        if (maxFailedLoginAttempts <= 0) {
            maxFailedLoginAttempts = 5;
        }
        if (lockoutMinutes <= 0) {
            lockoutMinutes = 15L;
        }
    }
}
