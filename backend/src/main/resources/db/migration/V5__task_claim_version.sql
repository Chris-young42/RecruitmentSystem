-- Monotonic ownership survives a manual retry, which resets the attempt budget.
ALTER TABLE ai_task ADD COLUMN claim_version BIGINT NOT NULL DEFAULT 0;
