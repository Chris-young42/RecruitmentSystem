-- A bookmark follows a job across published versions. Each account owns its own list.
CREATE TABLE job_bookmark (
  candidate_id BIGINT NOT NULL,
  job_id BIGINT NOT NULL,
  created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (candidate_id, job_id),
  INDEX ix_bookmark_recent (candidate_id, created_at, job_id),
  CONSTRAINT fk_bookmark_candidate FOREIGN KEY (candidate_id) REFERENCES user_account(id),
  CONSTRAINT fk_bookmark_job FOREIGN KEY (job_id) REFERENCES job(id)
);
CREATE INDEX ix_application_candidate_status ON application(candidate_id, status, id);
CREATE INDEX ix_interview_application ON interview(application_id);
CREATE INDEX ix_member_user ON job_member(user_id, job_id);
CREATE INDEX ix_report_application ON match_report(application_id, id);
