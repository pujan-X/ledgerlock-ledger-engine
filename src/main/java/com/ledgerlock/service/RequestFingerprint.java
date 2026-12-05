package com.ledgerlock.service;

import com.ledgerlock.dto.request.DepositRequest;
import com.ledgerlock.dto.request.ReverseTransactionRequest;
import com.ledgerlock.dto.request.TransferRequest;
import com.ledgerlock.dto.request.WithdrawalRequest;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;

/**
 * Computes deterministic SHA-256 request fingerprints from endpoint + normalized payload fields
 * so idempotency checks detect payload mutations even across formatting differences (e.g. 10.0 vs 10.00).
 */
public final class RequestFingerprint {

    private RequestFingerprint() {
    }

    public static String forTransfer(TransferRequest request) {
        return sha256(String.join("|",
                "POST:/api/v1/transfers",
                String.valueOf(request.fromAccountId()),
                String.valueOf(request.toAccountId()),
                normalizeAmount(request.amount()),
                normalizeText(request.description()),
                normalizeText(request.reference())
        ));
    }

    public static String forDeposit(DepositRequest request) {
        return sha256(String.join("|",
                "POST:/api/v1/deposits",
                String.valueOf(request.accountId()),
                normalizeAmount(request.amount()),
                normalizeText(request.description()),
                normalizeText(request.reference())
        ));
    }

    public static String forWithdrawal(WithdrawalRequest request) {
        return sha256(String.join("|",
                "POST:/api/v1/withdrawals",
                String.valueOf(request.accountId()),
                normalizeAmount(request.amount()),
                normalizeText(request.description()),
                normalizeText(request.reference())
        ));
    }

    public static String forReversal(UUID transactionId, ReverseTransactionRequest request) {
        String reason = request == null ? "" : normalizeText(request.reason());
        return sha256(String.join("|",
                "POST:/api/v1/transactions/" + transactionId + "/reverse",
                reason
        ));
    }

    private static String normalizeAmount(BigDecimal amount) {
        if (amount == null) {
            return "null";
        }
        return amount.stripTrailingZeros().toPlainString();
    }

    private static String normalizeText(String value) {
        return value == null ? "" : value.trim();
    }

    private static String sha256(String canonical) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm unavailable", ex);
        }
    }
}
