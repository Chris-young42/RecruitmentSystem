-- Append-only history scoped to the immutable job and resume versions of a submission.
CREATE TABLE verification_event (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  application_id BIGINT NOT NULL,
  report_id BIGINT NOT NULL,
  item_code VARCHAR(24) NOT NULL,
  requirement TEXT NOT NULL,
  actor BIGINT NOT NULL,
  action VARCHAR(16) NOT NULL,
  note TEXT NOT NULL,
  file_type VARCHAR(8),
  attachment MEDIUMBLOB,
  created_at TIMESTAMP(3) DEFAULT CURRENT_TIMESTAMP(3),
  INDEX by_item (application_id, item_code, id),
  FOREIGN KEY (application_id) REFERENCES application(id),
  FOREIGN KEY (report_id) REFERENCES match_report(id)
);
