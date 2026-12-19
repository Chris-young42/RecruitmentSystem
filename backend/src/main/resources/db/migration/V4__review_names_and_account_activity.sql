-- Decisions retain the submitted names even if a rejected draft is later renamed.
ALTER TABLE review_record
  ADD COLUMN company_name VARCHAR(120) NULL,
  ADD COLUMN job_title VARCHAR(120) NULL;
CREATE INDEX ix_audit_actor_recent ON audit_log(actor, id);
