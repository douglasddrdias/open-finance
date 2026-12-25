-- Credit card settings on accounts, monthly statements, statement payments, and installment metadata on transactions.

ALTER TABLE accounts ADD COLUMN credit_limit VARCHAR(512);
ALTER TABLE accounts ADD COLUMN statement_closing_day INTEGER;
ALTER TABLE accounts ADD COLUMN statement_due_day INTEGER;

CREATE TABLE credit_card_statements (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    account_id INTEGER NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
    reference_month VARCHAR(7) NOT NULL,
    period_start DATE NOT NULL,
    period_end DATE NOT NULL,
    closing_date DATE NOT NULL,
    due_date DATE NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'OPEN',
    declared_total VARCHAR(512),
    import_session_id INTEGER REFERENCES import_sessions(id) ON DELETE SET NULL,
    closed_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP,
    UNIQUE (account_id, reference_month)
);

CREATE INDEX idx_cc_statements_user_account ON credit_card_statements(user_id, account_id);
CREATE INDEX idx_cc_statements_account_month ON credit_card_statements(account_id, reference_month);
CREATE INDEX idx_cc_statements_status ON credit_card_statements(user_id, status);

CREATE TABLE credit_card_statement_payments (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    statement_id INTEGER NOT NULL REFERENCES credit_card_statements(id) ON DELETE CASCADE,
    transaction_id INTEGER NOT NULL REFERENCES transactions(id) ON DELETE CASCADE,
    amount_applied VARCHAR(512) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (statement_id, transaction_id)
);

CREATE INDEX idx_cc_stmt_payments_statement ON credit_card_statement_payments(statement_id);
CREATE INDEX idx_cc_stmt_payments_transaction ON credit_card_statement_payments(transaction_id);

ALTER TABLE transactions ADD COLUMN statement_id INTEGER REFERENCES credit_card_statements(id) ON DELETE SET NULL;
ALTER TABLE transactions ADD COLUMN installment_group_id VARCHAR(64);
ALTER TABLE transactions ADD COLUMN installment_number INTEGER;
ALTER TABLE transactions ADD COLUMN installment_total INTEGER;

CREATE INDEX idx_transactions_statement_id ON transactions(statement_id);
CREATE INDEX idx_transactions_installment_group ON transactions(account_id, installment_group_id);
