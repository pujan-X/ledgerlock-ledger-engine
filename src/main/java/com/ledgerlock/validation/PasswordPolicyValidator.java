package com.ledgerlock.validation;

import com.ledgerlock.exception.WeakPasswordException;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Set;

/**
 * Enforces password strength: minimum 12 characters, not present in a bundled common-password
 * dictionary, and must not contain the user's email or email local-part.
 */
@Component
public class PasswordPolicyValidator {

    public static final int MIN_PASSWORD_LENGTH = 12;
    public static final int MAX_PASSWORD_LENGTH = 128;

    private static final Set<String> COMMON_PASSWORDS = Set.of(
            "password1234",
            "password12345",
            "password1234!",
            "123456789012",
            "1234567890123",
            "qwerty123456",
            "qwertyuiop12",
            "admin1234567",
            "admin12345678",
            "administrator",
            "letmein12345",
            "welcome12345",
            "changeme1234",
            "changeme1234!",
            "iloveyou1234",
            "ledgerlock12",
            "ledgerlock123",
            "supersecret12",
            "aa1234567890",
            "passw0rd1234",
            "trustno12345",
            "dragon123456",
            "monkey123456",
            "football1234",
            "baseball1234",
            "princess1234",
            "sunshine1234"
    );

    public void validate(String password, String email) {
        if (password == null || password.length() < MIN_PASSWORD_LENGTH) {
            throw new WeakPasswordException(
                    "Password must be at least " + MIN_PASSWORD_LENGTH + " characters long"
            );
        }
        if (password.length() > MAX_PASSWORD_LENGTH) {
            throw new WeakPasswordException(
                    "Password must not exceed " + MAX_PASSWORD_LENGTH + " characters"
            );
        }
        String lowerPassword = password.toLowerCase(Locale.ROOT);
        if (COMMON_PASSWORDS.contains(lowerPassword)) {
            throw new WeakPasswordException("Password is too common; choose a stronger passphrase");
        }
        if (email != null && !email.isBlank()) {
            String lowerEmail = email.trim().toLowerCase(Locale.ROOT);
            if (lowerPassword.contains(lowerEmail)) {
                throw new WeakPasswordException("Password must not contain your email address");
            }
            int atIdx = lowerEmail.indexOf('@');
            if (atIdx >= 3) {
                String localPart = lowerEmail.substring(0, atIdx);
                if (lowerPassword.contains(localPart)) {
                    throw new WeakPasswordException("Password must not contain your email username");
                }
            }
        }
    }

    public boolean isWeakAdminSecret(String password) {
        if (password == null || password.length() < MIN_PASSWORD_LENGTH) {
            return true;
        }
        String lower = password.trim().toLowerCase(Locale.ROOT);
        return COMMON_PASSWORDS.contains(lower)
                || lower.contains("replace-with")
                || lower.contains("change-me")
                || lower.equals("adminadminadmin");
    }
}
