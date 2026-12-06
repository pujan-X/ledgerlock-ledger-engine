package com.ledgerlock.util;

import java.util.UUID;

/**
 * Masks PII and sensitive identifiers before writing structured application logs.
 */
public final class LogMasker {

    private LogMasker() {
    }

    public static String maskEmail(String email) {
        if (email == null || email.isBlank()) {
            return "***";
        }
        String trimmed = email.trim();
        int atIndex = trimmed.indexOf('@');
        if (atIndex <= 0) {
            return "***";
        }
        return trimmed.charAt(0) + "***" + trimmed.substring(atIndex);
    }

    public static String maskId(UUID id) {
        if (id == null) {
            return "null";
        }
        String str = id.toString();
        return str.substring(0, 4) + "****-****-****-********" + str.substring(str.length() - 4);
    }
}
