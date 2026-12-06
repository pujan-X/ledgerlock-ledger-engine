-- Add total_discrepancy_count to reconciliation_reports and account lockout tracking to users.
ALTER TABLE reconciliation_reports
    ADD COLUMN total_discrepancy_count INTEGER NOT NULL DEFAULT 0;

ALTER TABLE users
    ADD COLUMN failed_login_attempts INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN locked_until TIMESTAMPTZ;
