CREATE TABLE scholarship_notice_classifications (
  scholarship_id BIGINT UNSIGNED NOT NULL,
  version INT UNSIGNED NOT NULL,
  notice_type VARCHAR(24) NOT NULL,
  classification_source VARCHAR(16) NOT NULL,
  classification_reason VARCHAR(64) NOT NULL,
  classified_at DATETIME(6) NOT NULL,
  PRIMARY KEY (scholarship_id, version),
  KEY ix_notice_classifications_type (notice_type, scholarship_id, version),
  CONSTRAINT ck_notice_classifications_type
    CHECK (notice_type IN ('RECRUITMENT', 'RESULT', 'OTHER', 'REVIEW_PENDING')),
  CONSTRAINT ck_notice_classifications_source
    CHECK (classification_source IN ('RULE', 'REVIEWED')),
  CONSTRAINT fk_notice_classifications_version FOREIGN KEY (scholarship_id, version)
    REFERENCES scholarship_versions (scholarship_id, version) ON UPDATE RESTRICT ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;
