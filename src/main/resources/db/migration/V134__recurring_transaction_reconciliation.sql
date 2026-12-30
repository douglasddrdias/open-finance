-- Link generated transactions to their recurring rule and configure date tolerance for bank reconciliation.

ALTER TABLE transactions ADD COLUMN recurring_transaction_id INTEGER REFERENCES recurring_transactions(id) ON DELETE SET NULL;
ALTER TABLE transactions ADD COLUMN recurring_expected_date DATE;
CREATE INDEX idx_transactions_recurring_id ON transactions(recurring_transaction_id);

ALTER TABLE recurring_transactions ADD COLUMN date_tolerance_days INTEGER NOT NULL DEFAULT 5;
