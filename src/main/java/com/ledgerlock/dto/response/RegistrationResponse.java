package com.ledgerlock.dto.response;

public record RegistrationResponse(
        String status,
        String message
) {
    public static RegistrationResponse accepted() {
        return new RegistrationResponse(
                "ACCEPTED",
                "If the provided email is eligible, registration has been completed. Please sign in."
        );
    }
}
