-- Scope idempotency keys per initiating user so different users never collide on the same key.
ALTER TABLE transactions
    ADD COLUMN initiated_by UUID NOT NULL REFERENCES users (id),
    DROP CONSTRAINT uq_transactions_idempotency_key,
    ADD CONSTRAINT uq_transactions_initiated_by_idempotency_key UNIQUE (initiated_by, idempotency_key);

CREATE INDEX idx_transactions_initiated_by ON transactions (initiated_by);
