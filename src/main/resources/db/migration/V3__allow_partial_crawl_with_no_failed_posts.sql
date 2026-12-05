-- An incomplete list scan can be partial even when all discovered posts were handled.
ALTER TABLE crawl_runs
  DROP CHECK ck_12_07,
  ADD CONSTRAINT ck_12_08 CHECK (status <> 'PARTIAL_FAILED' OR collected_count + skipped_count > 0);
