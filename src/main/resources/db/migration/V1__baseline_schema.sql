-- Baseline schema for new MySQL 8.4 databases.
-- Existing databases must be reviewed and explicitly baselined before Flyway is enabled.

CREATE TABLE `users` (
  `user_id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `email` VARCHAR(254) NOT NULL,
  `password_hash` VARCHAR(255) NOT NULL,
  `role` VARCHAR(16) NOT NULL DEFAULT 'USER',
  `created_at` DATETIME(6) NOT NULL,
  `nickname` VARCHAR(30) NOT NULL,
  `terms_agreed_at` DATETIME(6) NOT NULL,
  `notification_agreed` TINYINT UNSIGNED NOT NULL DEFAULT 0,
  CONSTRAINT chk_users_notification_agreed CHECK (notification_agreed IN (0, 1)),
  PRIMARY KEY (`user_id`),
  UNIQUE KEY uk_01_01 (`email`),
  CONSTRAINT ck_01_01 CHECK (`role` IN ('USER','ADMIN'))
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE `student_profiles` (
  `user_id` BIGINT UNSIGNED NOT NULL,
  `department` VARCHAR(100) NULL DEFAULT NULL,
  `grade` SMALLINT UNSIGNED NULL DEFAULT NULL,
  `enrollment_status` VARCHAR(20) NULL DEFAULT NULL,
  `cumulative_gpa` DECIMAL(5,2) NULL DEFAULT NULL,
  `previous_semester_gpa` DECIMAL(5,2) NULL DEFAULT NULL,
  `income_bracket` SMALLINT UNSIGNED NULL DEFAULT NULL,
  `volunteer_hours` DECIMAL(10,2) NULL DEFAULT NULL,
  `age` SMALLINT UNSIGNED NULL DEFAULT NULL,
  `residence_address` VARCHAR(255) NULL DEFAULT NULL,
  `gender` VARCHAR(16) NULL DEFAULT NULL,
  `department_code` VARCHAR(100) NULL,
  `income_status` VARCHAR(20) NULL,
  `income_year` INT NULL,
  `income_semester` INT NULL,
  `income_scale` VARCHAR(20) NULL,
  `income_bracket_code` VARCHAR(2) NULL,
  `special_eligibility` VARCHAR(20) NULL,
  `volunteer_minutes` BIGINT NULL,
  `birth_date` DATE NULL,
  `residence_status` VARCHAR(20) NULL,
  `sido_code` VARCHAR(2) NULL,
  `sigungu_code` VARCHAR(5) NULL,
  `version` INT UNSIGNED NOT NULL DEFAULT 1,
  `updated_at` DATETIME(6) NOT NULL,
  PRIMARY KEY (`user_id`),
  CONSTRAINT ck_02_01 CHECK (grade IS NULL OR grade >= 1),
  CONSTRAINT ck_02_02 CHECK (cumulative_gpa IS NULL OR cumulative_gpa >= 0),
  CONSTRAINT ck_02_03 CHECK (previous_semester_gpa IS NULL OR previous_semester_gpa >= 0),
  CONSTRAINT ck_02_04 CHECK (volunteer_hours IS NULL OR volunteer_hours >= 0),
  CONSTRAINT ck_02_05 CHECK (version >= 1),
  CONSTRAINT ck_02_06 CHECK (enrollment_status IS NULL OR enrollment_status IN ('ENROLLED','ON_LEAVE','GRADUATED','OTHER')),
  CONSTRAINT ck_02_07 CHECK (gender IS NULL OR gender IN ('MALE','FEMALE','OTHER')),
  CONSTRAINT fk_01 FOREIGN KEY (`user_id`) REFERENCES `users` (`user_id`) ON UPDATE RESTRICT ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE `scholarships` (
  `scholarship_id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `source_site` VARCHAR(64) NOT NULL,
  `source_post_key` VARCHAR(191) NOT NULL,
  `source_item_key` VARCHAR(64) NOT NULL DEFAULT 'main',
  `processing_status` VARCHAR(20) NOT NULL DEFAULT 'PENDING',
  `processing_error_code` VARCHAR(64) NULL DEFAULT NULL,
  `processing_error_message` TEXT NULL DEFAULT NULL,
  `collected_at` DATETIME(6) NOT NULL,
  `status_updated_at` DATETIME(6) NOT NULL,
  PRIMARY KEY (`scholarship_id`),
  UNIQUE KEY uk_03_01 (`source_site`, `source_post_key`, `source_item_key`),
  KEY ix_03_01 (`collected_at`, `scholarship_id`),
  KEY ix_03_02 (`processing_status`, `scholarship_id`),
  CONSTRAINT ck_03_01 CHECK (`processing_status` IN ('PENDING','PROCESSING','READY','FAILED')),
  CONSTRAINT ck_03_02 CHECK ((processing_status='FAILED' AND processing_error_code IS NOT NULL AND processing_error_message IS NOT NULL) OR (processing_status<>'FAILED' AND processing_error_code IS NULL AND processing_error_message IS NULL))
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE `scholarship_versions` (
  `scholarship_id` BIGINT UNSIGNED NOT NULL,
  `version` INT UNSIGNED NOT NULL,
  `title` VARCHAR(255) NOT NULL,
  `organization` VARCHAR(255) NULL DEFAULT NULL,
  `description` TEXT NULL DEFAULT NULL,
  `application_start_at` DATETIME(6) NULL DEFAULT NULL,
  `application_end_at` DATETIME(6) NULL DEFAULT NULL,
  `application_period_text` TEXT NULL DEFAULT NULL,
  `source_url` VARCHAR(2048) NOT NULL,
  `source_text` LONGTEXT NULL DEFAULT NULL,
  `origin` VARCHAR(16) NOT NULL DEFAULT 'UNKNOWN',
  `source_attachments` LONGTEXT NULL,
  `changed_by_user_id` BIGINT UNSIGNED NULL DEFAULT NULL,
  `created_at` DATETIME(6) NOT NULL,
  PRIMARY KEY (`scholarship_id`, `version`),
  CONSTRAINT ck_04_01 CHECK (version >= 1),
  CONSTRAINT ck_04_02 CHECK (application_start_at IS NULL OR application_end_at IS NULL OR application_start_at <= application_end_at),
  CONSTRAINT fk_02 FOREIGN KEY (`scholarship_id`) REFERENCES `scholarships` (`scholarship_id`) ON UPDATE RESTRICT ON DELETE RESTRICT,
  CONSTRAINT fk_03 FOREIGN KEY (`changed_by_user_id`) REFERENCES `users` (`user_id`) ON UPDATE RESTRICT ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE `scholarship_conditions` (
  `scholarship_id` BIGINT UNSIGNED NOT NULL,
  `version` INT UNSIGNED NOT NULL,
  `condition_id` CHAR(36) NOT NULL,
  `field_name` VARCHAR(40) NOT NULL,
  `operator` VARCHAR(8) NOT NULL,
  `expected_value` JSON NULL DEFAULT NULL,
  `description` TEXT NOT NULL,
  `is_required` TINYINT UNSIGNED NOT NULL,
  `source_quote` TEXT NULL DEFAULT NULL,
  PRIMARY KEY (`scholarship_id`, `version`, `condition_id`),
  CONSTRAINT ck_05_01 CHECK (`operator` IN ('GTE','LTE','EQ','IN','TEXT')),
  CONSTRAINT ck_05_02 CHECK (is_required IN (0,1)),
  CONSTRAINT ck_05_03 CHECK ((`operator`='TEXT' AND expected_value IS NULL) OR (`operator`<>'TEXT' AND expected_value IS NOT NULL AND JSON_TYPE(expected_value)<>'NULL')),
  CONSTRAINT ck_05_04 CHECK (`field_name` IN ('department','grade','enrollmentStatus','cumulativeGpa','previousSemesterGpa','incomeBracket','volunteerHours','age','residenceAddress','gender','other')),
  CONSTRAINT fk_04 FOREIGN KEY (`scholarship_id`, `version`) REFERENCES `scholarship_versions` (`scholarship_id`, `version`) ON UPDATE RESTRICT ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE `scholarship_documents` (
  `document_id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `scholarship_id` BIGINT UNSIGNED NOT NULL,
  `file_name` VARCHAR(255) NOT NULL,
  `file_type` VARCHAR(8) NOT NULL,
  `s3_bucket` VARCHAR(63) NOT NULL,
  `s3_key` VARCHAR(1024) NOT NULL,
  `s3_version_id` VARCHAR(1024) NULL DEFAULT NULL,
  `sha256` CHAR(64) NOT NULL,
  `byte_size` BIGINT UNSIGNED NOT NULL,
  `source_file_url` VARCHAR(2048) NOT NULL,
  `created_at` DATETIME(6) NOT NULL,
  PRIMARY KEY (`document_id`),
  UNIQUE KEY uk_06_01 (`scholarship_id`, `document_id`),
  UNIQUE KEY uk_06_02 (`scholarship_id`, `sha256`),
  CONSTRAINT ck_06_01 CHECK (`file_type` IN ('PDF','HWP')),
  CONSTRAINT ck_06_02 CHECK (byte_size > 0),
  CONSTRAINT fk_05 FOREIGN KEY (`scholarship_id`) REFERENCES `scholarships` (`scholarship_id`) ON UPDATE RESTRICT ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE `version_documents` (
  `scholarship_id` BIGINT UNSIGNED NOT NULL,
  `version` INT UNSIGNED NOT NULL,
  `document_id` BIGINT UNSIGNED NOT NULL,
  PRIMARY KEY (`scholarship_id`, `version`, `document_id`),
  CONSTRAINT fk_06 FOREIGN KEY (`scholarship_id`, `version`) REFERENCES `scholarship_versions` (`scholarship_id`, `version`) ON UPDATE RESTRICT ON DELETE RESTRICT,
  CONSTRAINT fk_07 FOREIGN KEY (`scholarship_id`, `document_id`) REFERENCES `scholarship_documents` (`scholarship_id`, `document_id`) ON UPDATE RESTRICT ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE `analyses` (
  `analysis_id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `user_id` BIGINT UNSIGNED NOT NULL,
  `profile_version` INT UNSIGNED NOT NULL,
  `profile_snapshot` JSON NOT NULL,
  `status` VARCHAR(16) NOT NULL DEFAULT 'QUEUED',
  `failure_code` VARCHAR(64) NULL DEFAULT NULL,
  `failure_message` TEXT NULL DEFAULT NULL,
  `created_at` DATETIME(6) NOT NULL,
  `started_at` DATETIME(6) NULL DEFAULT NULL,
  `completed_at` DATETIME(6) NULL DEFAULT NULL,
  PRIMARY KEY (`analysis_id`),
  UNIQUE KEY uk_08_01 (`analysis_id`, `user_id`),
  KEY ix_08_01 (`user_id`, `created_at`, `analysis_id`),
  KEY ix_08_02 (`status`, `created_at`, `analysis_id`),
  CONSTRAINT ck_08_01 CHECK (profile_version >= 1),
  CONSTRAINT ck_08_02 CHECK (JSON_TYPE(profile_snapshot)='OBJECT'),
  CONSTRAINT ck_08_03 CHECK (`status` IN ('QUEUED','RUNNING','COMPLETED','FAILED')),
  CONSTRAINT ck_08_04 CHECK ((status IN ('COMPLETED','FAILED') AND completed_at IS NOT NULL) OR (status IN ('QUEUED','RUNNING') AND completed_at IS NULL)),
  CONSTRAINT ck_08_05 CHECK ((status='FAILED' AND failure_code IS NOT NULL AND failure_message IS NOT NULL) OR (status<>'FAILED' AND failure_code IS NULL AND failure_message IS NULL)),
  CONSTRAINT ck_08_06 CHECK (started_at IS NULL OR started_at >= created_at),
  CONSTRAINT ck_08_07 CHECK (completed_at IS NULL OR completed_at >= created_at),
  CONSTRAINT ck_08_08 CHECK ((status='QUEUED' AND started_at IS NULL) OR (status IN ('RUNNING','COMPLETED') AND started_at IS NOT NULL) OR status='FAILED'),
  CONSTRAINT ck_08_09 CHECK (started_at IS NULL OR completed_at IS NULL OR completed_at >= started_at),
  CONSTRAINT fk_08 FOREIGN KEY (`user_id`) REFERENCES `users` (`user_id`) ON UPDATE RESTRICT ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE `analysis_items` (
  `analysis_id` BIGINT UNSIGNED NOT NULL,
  `scholarship_id` BIGINT UNSIGNED NOT NULL,
  `scholarship_version` INT UNSIGNED NOT NULL,
  `processing_status_snapshot` VARCHAR(20) NOT NULL,
  `exclusion_reason` VARCHAR(32) NULL DEFAULT NULL,
  `eligibility_status` VARCHAR(16) NULL DEFAULT NULL,
  `application_period_status` VARCHAR(16) NULL DEFAULT NULL,
  `application_period_message` TEXT NULL DEFAULT NULL,
  `reasons` JSON NULL DEFAULT NULL,
  `unmet_conditions` JSON NULL DEFAULT NULL,
  `unresolved_conditions` JSON NULL DEFAULT NULL,
  `evidence_status` VARCHAR(16) NULL DEFAULT NULL,
  `evidence_message` TEXT NULL DEFAULT NULL,
  `result_completed_at` DATETIME(6) NULL DEFAULT NULL,
  PRIMARY KEY (`analysis_id`, `scholarship_id`),
  UNIQUE KEY uk_09_01 (`analysis_id`, `scholarship_id`, `scholarship_version`),
  KEY ix_09_01 (`analysis_id`, `exclusion_reason`, `eligibility_status`, `scholarship_id`),
  CONSTRAINT ck_09_01 CHECK (`processing_status_snapshot` IN ('PENDING','PROCESSING','READY','FAILED')),
  CONSTRAINT ck_09_02 CHECK (`exclusion_reason` IN ('PROCESSING_PENDING','PROCESSING_FAILED','DEADLINE_PASSED')),
  CONSTRAINT ck_09_03 CHECK (`eligibility_status` IN ('ELIGIBLE','INELIGIBLE','NEEDS_REVIEW')),
  CONSTRAINT ck_09_04 CHECK (`application_period_status` IN ('NOT_STARTED','OPEN','CLOSED','UNKNOWN')),
  CONSTRAINT ck_09_05 CHECK (`evidence_status` IN ('AVAILABLE','PARTIAL','UNAVAILABLE')),
  CONSTRAINT ck_09_06 CHECK ((eligibility_status IS NULL AND application_period_status IS NULL AND application_period_message IS NULL AND reasons IS NULL AND unmet_conditions IS NULL AND unresolved_conditions IS NULL AND evidence_status IS NULL AND evidence_message IS NULL AND result_completed_at IS NULL) OR (exclusion_reason IS NULL AND eligibility_status IS NOT NULL AND application_period_status IS NOT NULL AND reasons IS NOT NULL AND unmet_conditions IS NOT NULL AND unresolved_conditions IS NOT NULL AND evidence_status IS NOT NULL AND result_completed_at IS NOT NULL)),
  CONSTRAINT ck_09_07 CHECK (reasons IS NULL OR (JSON_TYPE(reasons)='ARRAY' AND JSON_LENGTH(reasons)>=1)),
  CONSTRAINT ck_09_08 CHECK (unmet_conditions IS NULL OR JSON_TYPE(unmet_conditions)='ARRAY'),
  CONSTRAINT ck_09_09 CHECK (unresolved_conditions IS NULL OR JSON_TYPE(unresolved_conditions)='ARRAY'),
  CONSTRAINT ck_09_10 CHECK (application_period_status IS NULL OR application_period_status<>'UNKNOWN' OR application_period_message IS NOT NULL),
  CONSTRAINT ck_09_11 CHECK (evidence_status IS NULL OR evidence_status='AVAILABLE' OR evidence_message IS NOT NULL),
  CONSTRAINT ck_09_12 CHECK (exclusion_reason IS NULL OR exclusion_reason<>'PROCESSING_FAILED' OR processing_status_snapshot='FAILED'),
  CONSTRAINT ck_09_13 CHECK (exclusion_reason IS NULL OR exclusion_reason<>'PROCESSING_PENDING' OR processing_status_snapshot IN ('PENDING','PROCESSING')),
  CONSTRAINT ck_09_14 CHECK (exclusion_reason IS NOT NULL OR processing_status_snapshot='READY'),
  CONSTRAINT fk_09 FOREIGN KEY (`analysis_id`) REFERENCES `analyses` (`analysis_id`) ON UPDATE RESTRICT ON DELETE RESTRICT,
  CONSTRAINT fk_10 FOREIGN KEY (`scholarship_id`, `scholarship_version`) REFERENCES `scholarship_versions` (`scholarship_id`, `version`) ON UPDATE RESTRICT ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE `analysis_evidence` (
  `evidence_id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `analysis_id` BIGINT UNSIGNED NOT NULL,
  `scholarship_id` BIGINT UNSIGNED NOT NULL,
  `scholarship_version` INT UNSIGNED NOT NULL,
  `condition_id` CHAR(36) NOT NULL,
  `document_id` BIGINT UNSIGNED NULL DEFAULT NULL,
  `quote` TEXT NOT NULL,
  `explanation` TEXT NOT NULL,
  `page_number` INT UNSIGNED NULL DEFAULT NULL,
  `section_label` VARCHAR(255) NULL DEFAULT NULL,
  `source_url` VARCHAR(2048) NOT NULL,
  PRIMARY KEY (`evidence_id`),
  KEY ix_10_01 (`analysis_id`, `scholarship_id`, `evidence_id`),
  CONSTRAINT ck_10_01 CHECK (page_number IS NULL OR page_number >= 1),
  CONSTRAINT ck_10_02 CHECK (document_id IS NOT NULL OR page_number IS NULL),
  CONSTRAINT fk_11 FOREIGN KEY (`analysis_id`, `scholarship_id`, `scholarship_version`) REFERENCES `analysis_items` (`analysis_id`, `scholarship_id`, `scholarship_version`) ON UPDATE RESTRICT ON DELETE RESTRICT,
  CONSTRAINT fk_12 FOREIGN KEY (`scholarship_id`, `scholarship_version`, `condition_id`) REFERENCES `scholarship_conditions` (`scholarship_id`, `version`, `condition_id`) ON UPDATE RESTRICT ON DELETE RESTRICT,
  CONSTRAINT fk_13 FOREIGN KEY (`scholarship_id`, `scholarship_version`, `document_id`) REFERENCES `version_documents` (`scholarship_id`, `version`, `document_id`) ON UPDATE RESTRICT ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE `notifications` (
  `notification_id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `user_id` BIGINT UNSIGNED NOT NULL,
  `scholarship_id` BIGINT UNSIGNED NOT NULL,
  `analysis_id` BIGINT UNSIGNED NULL DEFAULT NULL,
  `type` VARCHAR(32) NOT NULL,
  `message` TEXT NOT NULL,
  `event_key` VARCHAR(191) NOT NULL,
  `created_at` DATETIME(6) NOT NULL,
  PRIMARY KEY (`notification_id`),
  UNIQUE KEY uk_11_01 (`user_id`, `event_key`),
  KEY ix_11_01 (`user_id`, `created_at`, `notification_id`),
  CONSTRAINT ck_11_01 CHECK (`type` IN ('NEW_SCHOLARSHIP','DEADLINE_APPROACHING','ELIGIBLE_SCHOLARSHIP')),
  CONSTRAINT ck_11_02 CHECK ((type='ELIGIBLE_SCHOLARSHIP' AND analysis_id IS NOT NULL) OR (type<>'ELIGIBLE_SCHOLARSHIP' AND analysis_id IS NULL)),
  CONSTRAINT fk_14 FOREIGN KEY (`user_id`) REFERENCES `users` (`user_id`) ON UPDATE RESTRICT ON DELETE RESTRICT,
  CONSTRAINT fk_15 FOREIGN KEY (`scholarship_id`) REFERENCES `scholarships` (`scholarship_id`) ON UPDATE RESTRICT ON DELETE RESTRICT,
  CONSTRAINT fk_16 FOREIGN KEY (`analysis_id`, `user_id`) REFERENCES `analyses` (`analysis_id`, `user_id`) ON UPDATE RESTRICT ON DELETE RESTRICT,
  CONSTRAINT fk_17 FOREIGN KEY (`analysis_id`, `scholarship_id`) REFERENCES `analysis_items` (`analysis_id`, `scholarship_id`) ON UPDATE RESTRICT ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE `crawl_runs` (
  `crawl_run_id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `source_url` VARCHAR(2048) NOT NULL,
  `status` VARCHAR(20) NOT NULL DEFAULT 'RUNNING',
  `started_at` DATETIME(6) NOT NULL,
  `finished_at` DATETIME(6) NULL DEFAULT NULL,
  `discovered_count` INT UNSIGNED NOT NULL DEFAULT 0,
  `collected_count` INT UNSIGNED NOT NULL DEFAULT 0,
  `skipped_count` INT UNSIGNED NOT NULL DEFAULT 0,
  `failed_count` INT UNSIGNED NOT NULL DEFAULT 0,
  `request_id` VARCHAR(64) NOT NULL,
  PRIMARY KEY (`crawl_run_id`),
  KEY ix_12_01 (`started_at`, `crawl_run_id`),
  KEY ix_12_02 (`status`, `started_at`, `crawl_run_id`),
  CONSTRAINT ck_12_01 CHECK (`status` IN ('RUNNING','SUCCEEDED','PARTIAL_FAILED','FAILED')),
  CONSTRAINT ck_12_02 CHECK ((status='RUNNING' AND finished_at IS NULL) OR (status<>'RUNNING' AND finished_at IS NOT NULL)),
  CONSTRAINT ck_12_03 CHECK (finished_at IS NULL OR finished_at >= started_at),
  CONSTRAINT ck_12_04 CHECK (collected_count+skipped_count+failed_count <= discovered_count),
  CONSTRAINT ck_12_05 CHECK (status='RUNNING' OR discovered_count=collected_count+skipped_count+failed_count),
  CONSTRAINT ck_12_06 CHECK (status<>'SUCCEEDED' OR failed_count=0),
  CONSTRAINT ck_12_07 CHECK (status<>'PARTIAL_FAILED' OR (failed_count>0 AND collected_count+skipped_count>0))
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE `crawl_errors` (
  `crawl_error_id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `crawl_run_id` BIGINT UNSIGNED NOT NULL,
  `code` VARCHAR(64) NOT NULL,
  `message` TEXT NOT NULL,
  `source_url` VARCHAR(2048) NULL DEFAULT NULL,
  `occurred_at` DATETIME(6) NOT NULL,
  PRIMARY KEY (`crawl_error_id`),
  KEY ix_13_01 (`crawl_run_id`, `occurred_at`, `crawl_error_id`),
  CONSTRAINT ck_13_01 CHECK (`code` IN ('CRAWL_FETCH_FAILED','DOCUMENT_FETCH_FAILED','STORAGE_FAILED')),
  CONSTRAINT fk_18 FOREIGN KEY (`crawl_run_id`) REFERENCES `crawl_runs` (`crawl_run_id`) ON UPDATE RESTRICT ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE scholarship_crawl_state (
  scholarship_id BIGINT UNSIGNED NOT NULL PRIMARY KEY,
  last_source_fingerprint CHAR(64) NULL,
  last_imported_version INT UNSIGNED NOT NULL DEFAULT 0,
  candidate_payload LONGTEXT NULL,
  candidate_fingerprint CHAR(64) NULL,
  requires_review BOOLEAN NOT NULL DEFAULT FALSE,
  observed_at DATETIME(6) NOT NULL,
  CONSTRAINT fk_crawl_state_scholarship FOREIGN KEY (scholarship_id)
    REFERENCES scholarships(scholarship_id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE crawler_leases (
  name VARCHAR(64) NOT NULL PRIMARY KEY,
  owner VARCHAR(64) NULL,
  locked_until DATETIME(6) NOT NULL,
  cancelled BOOLEAN NOT NULL DEFAULT FALSE
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;
