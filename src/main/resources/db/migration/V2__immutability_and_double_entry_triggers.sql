-- LedgerLock Immutability & Double-Entry Enforcement Triggers (V2)

-- 1. Enforce append-only semantics on ledger_entries: reject UPDATE and DELETE unconditionally.
CREATE OR REPLACE FUNCTION prevent_append_only_mutation()
RETURNS TRIGGER AS $$
BEGIN
    RAISE EXCEPTION '% is append-only: % operations are forbidden', TG_TABLE_NAME, TG_OP
        USING ERRCODE = 'restrict_violation';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_ledger_entries_immutable
    BEFORE UPDATE OR DELETE ON ledger_entries
    FOR EACH ROW
    EXECUTE FUNCTION prevent_append_only_mutation();

-- 2. Enforce append-only semantics on audit_log as well.
CREATE TRIGGER trg_audit_log_immutable
    BEFORE UPDATE OR DELETE ON audit_log
    FOR EACH ROW
    EXECUTE FUNCTION prevent_append_only_mutation();

-- 3. Enforce double-entry balance per transaction at commit time (sum(debits) == sum(credits), >= 2 legs).
CREATE OR REPLACE FUNCTION verify_transaction_balanced()
RETURNS TRIGGER AS $$
DECLARE
    debit_sum   NUMERIC(19, 4);
    credit_sum  NUMERIC(19, 4);
    entry_count BIGINT;
BEGIN
    SELECT
        COALESCE(SUM(CASE WHEN direction = 'DEBIT' THEN amount ELSE 0 END), 0),
        COALESCE(SUM(CASE WHEN direction = 'CREDIT' THEN amount ELSE 0 END), 0),
        COUNT(*)
    INTO debit_sum, credit_sum, entry_count
    FROM ledger_entries
    WHERE transaction_id = NEW.transaction_id;

    IF entry_count < 2 OR debit_sum <> credit_sum THEN
        RAISE EXCEPTION 'Double-entry invariant violated for transaction %: debits=%, credits=%, entries=%',
            NEW.transaction_id, debit_sum, credit_sum, entry_count
            USING ERRCODE = 'check_violation';
    END IF;

    RETURN NULL;
END;
$$ LANGUAGE plpgsql;

CREATE CONSTRAINT TRIGGER trg_verify_transaction_balanced
    AFTER INSERT ON ledger_entries
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW
    EXECUTE FUNCTION verify_transaction_balanced();
