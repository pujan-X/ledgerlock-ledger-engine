-- Ensure at most one system settlement account exists per currency.
CREATE UNIQUE INDEX uq_accounts_system_settlement_currency
    ON accounts (currency)
    WHERE name LIKE 'SYSTEM_SETTLEMENT_%';

