package com.ledgerlock.dto.response;

import com.ledgerlock.domain.enums.UserRole;

import java.time.OffsetDateTime;
import java.util.Set;
import java.util.UUID;

public record UserResponse(
        UUID id,
        String email,
        String fullName,
        Set<UserRole> roles,
        OffsetDateTime createdAt
) {
}
