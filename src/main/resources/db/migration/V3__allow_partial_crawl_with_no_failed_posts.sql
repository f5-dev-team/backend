-- Both the baseline schema and the legacy crawler schema enforced this rule under different names.
SET @crawl_partial_legacy_drop = (
  SELECT GROUP_CONCAT(CONCAT('DROP CHECK ', CONSTRAINT_NAME) ORDER BY CONSTRAINT_NAME SEPARATOR ', ')
  FROM information_schema.TABLE_CONSTRAINTS
  WHERE TABLE_SCHEMA = DATABASE()
    AND TABLE_NAME = 'crawl_runs'
    AND CONSTRAINT_TYPE = 'CHECK'
    AND CONSTRAINT_NAME IN ('ck_12_07', 'chk_cr_partial_failed')
);

SET @crawl_partial_ddl = CONCAT(
  'ALTER TABLE crawl_runs ',
  COALESCE(CONCAT(@crawl_partial_legacy_drop, ', '), ''),
  'ADD CONSTRAINT ck_12_08 CHECK (status <> ''PARTIAL_FAILED'' OR collected_count + skipped_count > 0)'
);

PREPARE crawl_partial_statement FROM @crawl_partial_ddl;
EXECUTE crawl_partial_statement;
DEALLOCATE PREPARE crawl_partial_statement;
