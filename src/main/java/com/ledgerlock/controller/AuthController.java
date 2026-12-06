package com.ledgerlock.controller;

import com.ledgerlock.dto.request.LoginRequest;
import com.ledgerlock.dto.request.RefreshTokenRequest;
import com.ledgerlock.dto.request.RegisterRequest;
import com.ledgerlock.dto.response.AuthResponse;
import com.ledgerlock.dto.response.RegistrationResponse;
import com.ledgerlock.service.AuthService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "Auth", description = "Customer registration, login, refresh rotation, and session revocation")
public class AuthController {

    private static final String PROBLEM_JSON = "application/problem+json";

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/register")
    @Operation(
            summary = "Register a new customer account (always returns 202 to prevent enumeration)",
            description = "Self-registration always creates a CUSTOMER user with BCrypt password hashing and password strength enforcement."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "202", description = "Registration request accepted"),
            @ApiResponse(responseCode = "400", description = "Validation or weak password error (VALIDATION_ERROR, WEAK_PASSWORD)",
                    content = @Content(mediaType = PROBLEM_JSON, examples = @ExampleObject(value = """
                            {"type":"https://ledgerlock.dev/problems/weak-password","title":"Bad Request","status":400,"detail":"Password must be at least 12 characters long","code":"WEAK_PASSWORD","requestId":"7b2f8d4e-..."}"""))),
            @ApiResponse(responseCode = "429", description = "IP rate limit exceeded (RATE_LIMITED)", content = @Content(mediaType = PROBLEM_JSON))
    })
    public ResponseEntity<RegistrationResponse> register(@Valid @RequestBody RegisterRequest request) {
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(authService.register(request));
    }

    @PostMapping("/login")
    @Operation(summary = "Authenticate credentials and issue access (15m) + rotating refresh JWT tokens")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Authenticated"),
            @ApiResponse(responseCode = "400", description = "Validation failed (VALIDATION_ERROR)", content = @Content(mediaType = PROBLEM_JSON)),
            @ApiResponse(responseCode = "401", description = "Invalid credentials or temporarily locked account (UNAUTHORIZED)",
                    content = @Content(mediaType = PROBLEM_JSON, examples = @ExampleObject(value = """
                            {"type":"https://ledgerlock.dev/problems/unauthorized","title":"Unauthorized","status":401,"detail":"Invalid email or password","code":"UNAUTHORIZED","requestId":"7b2f8d4e-..."}"""))),
            @ApiResponse(responseCode = "429", description = "Login rate limit exceeded by IP or email (RATE_LIMITED)", content = @Content(mediaType = PROBLEM_JSON))
    })
    public ResponseEntity<AuthResponse> login(@Valid @RequestBody LoginRequest request) {
        return ResponseEntity.ok(authService.login(request));
    }

    @PostMapping("/refresh")
    @Operation(summary = "Rotate a valid refresh token for a new access + refresh token pair")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Token pair rotated"),
            @ApiResponse(responseCode = "400", description = "Validation failed (VALIDATION_ERROR)", content = @Content(mediaType = PROBLEM_JSON)),
            @ApiResponse(responseCode = "401", description = "Invalid, expired, revoked, or reused refresh token — triggers family revocation (UNAUTHORIZED)", content = @Content(mediaType = PROBLEM_JSON))
    })
    public ResponseEntity<AuthResponse> refresh(@Valid @RequestBody RefreshTokenRequest request) {
        return ResponseEntity.ok(authService.refresh(request));
    }

    @PostMapping("/logout")
    @Operation(summary = "Revoke the active refresh-token session family")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Session family revoked"),
            @ApiResponse(responseCode = "400", description = "Validation failed (VALIDATION_ERROR)", content = @Content(mediaType = PROBLEM_JSON)),
            @ApiResponse(responseCode = "401", description = "Invalid refresh token (UNAUTHORIZED)", content = @Content(mediaType = PROBLEM_JSON))
    })
    public ResponseEntity<Void> logout(@Valid @RequestBody RefreshTokenRequest request) {
        authService.logout(request);
        return ResponseEntity.noContent().build();
    }
}
