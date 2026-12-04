-- LedgerLock Core Schema (V1)
-- Migration-driven PostgreSQL 16 schema for double-entry ledger, auth, audit, and reconciliation.

CREATE TABLE roles (
    id   SMALLSERIAL PRIMARY KEY,
    name VARCHAR(32) NOT NULL,
    CONSTRAINT uq_roles_name UNIQUE (name),
    CONSTRAINT chk_roles_name CHECK (name IN ('ADMIN', 'CUSTOMER'))
);

INSERT INTO roles (name) VALUES ('ADMIN'), ('CUSTOMER');

CREATE TABLE users (
    id            UUID PRIMARY KEY,
    email         VARCHAR(255) NOT NULL,
    full_name     VARCHAR(150) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    enabled       BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_users_email UNIQUE (email)
);

CREATE TABLE user_roles (
    user_id UUID     NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    role_id SMALLINT NOT NULL REFERENCES roles (id) ON DELETE RESTRICT,
    PRIMARY KEY (user_id, role_id)
);

CREATE TABLE accounts (
    id              UUID           PRIMARY KEY,
    owner_id        UUID           NOT NULL REFERENCES users (id),
    name            VARCHAR(120)   NOT NULL,
    type            VARCHAR(32)    NOT NULL,
    currency        VARCHAR(3)     NOT NULL,
    cached_balance  NUMERIC(19, 4) NOT NULL DEFAULT 0.0000,
    allow_overdraft BOOLEAN        NOT NULL DEFAULT FALSE,
    status          VARCHAR(20)    NOT NULL DEFAULT 'ACTIVE',
    created_at      TIMESTAMPTZ    NOT NULL DEFAULT NOW(),
    version         BIGINT         NOT NULL DEFAULT 0,
    CONSTRAINT chk_accounts_type CHECK (type IN ('ASSET', 'LIABILITY', 'EQUITY', 'REVENUE', 'EXPENSE', 'CUSTOMER_WALLET')),
    CONSTRAINT chk_accounts_currency CHECK (currency ~ '^[A-Z]{3}$'),
    CONSTRAINT chk_accounts_status CHECK (status IN ('ACTIVE', 'FROZEN', 'CLOSED')),
    CONSTRAINT chk_accounts_no_negative_balance CHECK (allow_overdraft = TRUE OR cached_balance >= 0)
);

CREATE INDEX idx_accounts_owner_id ON accounts (owner_id);
CREATE INDEX idx_accounts_type_currency ON accounts (type, currency);

CREATE TABLE transactions (
    id              UUID         PRIMARY KEY,
    idempotency_key VARCHAR(128) NOT NULL,
    request_hash    VARCHAR(64)  NOT NULL,
    type            VARCHAR(20)  NOT NULL,
    status          VARCHAR(20)  NOT NULL,
    description     VARCHAR(500),
    reference       VARCHAR(128),
    reversal_of     UUID         REFERENCES transactions (id),
    request_id      VARCHAR(64)  NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_transactions_idempotency_key UNIQUE (idempotency_key),
    CONSTRAINT chk_transactions_type CHECK (type IN ('TRANSFER', 'DEPOSIT', 'WITHDRAWAL', 'REVERSAL')),
    CONSTRAINT chk_transactions_status CHECK (status IN ('POSTED', 'FAILED', 'REVERSED'))
);

CREATE UNIQUE INDEX uq_transactions_reversal_of
    ON transactions (reversal_of)
    WHERE reversal_of IS NOT NULL;

CREATE INDEX idx_transactions_created_at ON transactions (created_at DESC);

CREATE TABLE ledger_entries (
    id             BIGSERIAL      PRIMARY KEY,
    transaction_id UUID           NOT NULL REFERENCES transactions (id),
    account_id     UUID           NOT NULL REFERENCES accounts (id),
    direction      VARCHAR(10)    NOT NULL,
    amount         NUMERIC(19, 4) NOT NULL,
    balance_after  NUMERIC(19, 4) NOT NULL,
    created_at     TIMESTAMPTZ    NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_ledger_entries_direction CHECK (direction IN ('DEBIT', 'CREDIT')),
    CONSTRAINT chk_ledger_entries_amount_positive CHECK (amount > 0)
);

CREATE INDEX idx_ledger_entries_account_created ON ledger_entries (account_id, created_at);
CREATE INDEX idx_ledger_entries_transaction_id ON ledger_entries (transaction_id);

CREATE TABLE audit_log (
    id         BIGSERIAL    PRIMARY KEY,
    request_id VARCHAR(64)  NOT NULL,
    actor      VARCHAR(255) NOT NULL,
    action     VARCHAR(64)  NOT NULL,
    entity     VARCHAR(64)  NOT NULL,
    entity_id  VARCHAR(64)  NOT NULL,
    payload    JSONB,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_audit_log_entity ON audit_log (entity, entity_id);
CREATE INDEX idx_audit_log_request_id ON audit_log (request_id);
CREATE INDEX idx_audit_log_created_at ON audit_log (created_at DESC);

CREATE TABLE reconciliation_reports (
    id                  UUID           PRIMARY KEY,
    status              VARCHAR(24)    NOT NULL,
    accounts_checked    INTEGER        NOT NULL,
    mismatched_accounts INTEGER        NOT NULL,
    total_debits        NUMERIC(19, 4) NOT NULL,
    total_credits       NUMERIC(19, 4) NOT NULL,
    global_balanced     BOOLEAN        NOT NULL,
    discrepancies       JSONB          NOT NULL DEFAULT '[]'::jsonb,
    triggered_by        VARCHAR(255)   NOT NULL,
    request_id          VARCHAR(64)    NOT NULL,
    created_at          TIMESTAMPTZ    NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_reconciliation_status CHECK (status IN ('MATCHED', 'MISMATCH_DETECTED'))
);

CREATE INDEX idx_reconciliation_reports_created_at ON reconciliation_reports (created_at DESC);
