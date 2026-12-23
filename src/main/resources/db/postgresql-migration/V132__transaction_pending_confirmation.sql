-- Mark imported transactions that fell back to uncategorized / generic "Other" as pending confirmation.
ALTER TABLE transactions ADD COLUMN pending_confirmation BOOLEAN NOT NULL DEFAULT FALSE;
CREATE INDEX idx_transactions_pending_confirmation
    ON transactions(user_id, pending_confirmation, is_deleted);
