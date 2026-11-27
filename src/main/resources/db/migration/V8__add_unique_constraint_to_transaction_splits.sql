-- 1. Remove existing duplicate splits if any exist in target database before creating unique index
DELETE FROM transaction_splits
WHERE id NOT IN (
    SELECT MIN(id)
    FROM transaction_splits
    GROUP BY transaction_id, friend_id
);

-- 2. Create unique index to guarantee uniqueness of (transaction_id, friend_id)
CREATE UNIQUE INDEX IF NOT EXISTS uq_transaction_splits_txn_friend
ON transaction_splits(transaction_id, friend_id);
