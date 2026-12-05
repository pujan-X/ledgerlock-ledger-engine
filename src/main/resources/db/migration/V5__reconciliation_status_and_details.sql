-- Align reconciliation_reports statuses with OK / DRIFT_DETECTED and store transaction & currency check details.
ALTER TABLE reconciliation_reports
    DROP CONSTRAINT chk_reconciliation_status,
    ADD CONSTRAINT chk_reconciliation_status CHECK (status IN ('OK', 'DRIFT_DETECTED')),
    ADD COLUMN unbalanced_transactions INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN currency_totals JSONB NOT NULL DEFAULT '{}'::jsonb;
