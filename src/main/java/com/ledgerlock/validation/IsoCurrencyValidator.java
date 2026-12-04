package com.ledgerlock.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

import java.util.Currency;
import java.util.Set;

public class IsoCurrencyValidator implements ConstraintValidator<ValidCurrency, String> {

    private static final Set<String> NON_TRANSACTABLE_CODES = Set.of("XXX", "XTS");

    public static boolean isValidIso4217(String value) {
        if (value == null) {
            return false;
        }
        String normalized = value.trim().toUpperCase();
        if (!normalized.matches("^[A-Z]{3}$") || NON_TRANSACTABLE_CODES.contains(normalized)) {
            return false;
        }
        try {
            Currency.getInstance(normalized);
            return true;
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    @Override
    public boolean isValid(String value, ConstraintValidatorContext context) {
        if (value == null || value.isBlank()) {
            return true; // @NotBlank handles presence
        }
        return isValidIso4217(value);
    }
}
