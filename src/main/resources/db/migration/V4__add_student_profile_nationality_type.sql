ALTER TABLE student_profiles
  ADD COLUMN nationality_type VARCHAR(16) NULL,
  ADD CONSTRAINT ck_student_profile_nationality_type
    CHECK (nationality_type IS NULL OR nationality_type IN ('KOREAN', 'FOREIGNER'));
