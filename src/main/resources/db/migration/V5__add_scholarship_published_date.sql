ALTER TABLE scholarship_versions ADD COLUMN published_date DATE NULL;

-- Only the current imported crawler version may receive metadata from its matching source snapshot.
WITH safe_payloads AS (
    SELECT scholarship_id, last_imported_version,
           CASE WHEN JSON_VALID(candidate_payload) THEN candidate_payload END AS payload
    FROM scholarship_crawl_state
    WHERE requires_review = FALSE
      AND candidate_fingerprint = last_source_fingerprint
      AND last_imported_version > 0
),
source_posts AS (
    SELECT scholarship_id, last_imported_version,
           CASE WHEN JSON_TYPE(JSON_EXTRACT(payload, '$.post')) = 'OBJECT'
                THEN JSON_EXTRACT(payload, '$.post') ELSE payload END AS post
    FROM safe_payloads
),
candidates AS (
    SELECT scholarship_id, last_imported_version,
           JSON_UNQUOTE(JSON_EXTRACT(post, '$.postKey')) AS source_post_key,
           JSON_UNQUOTE(JSON_EXTRACT(post, '$.title')) AS title,
           JSON_UNQUOTE(JSON_EXTRACT(post, '$.sourceUrl')) AS source_url,
           JSON_UNQUOTE(JSON_EXTRACT(post, '$.bodyHtml')) AS source_text,
           JSON_UNQUOTE(JSON_EXTRACT(post, '$.publishedDate')) AS date_text
    FROM source_posts
),
validated AS (
    SELECT candidates.*,
           CASE WHEN date_text REGEXP '^[1-9][0-9]{3}-(0[1-9]|1[0-2])-(0[1-9]|[12][0-9]|3[01])$'
                THEN CASE WHEN CAST(RIGHT(date_text, 2) AS UNSIGNED)
                         <= DAY(LAST_DAY(CONCAT(LEFT(date_text, 7), '-01')))
                          THEN CAST(date_text AS DATE) END
           END AS published_date
    FROM candidates
)
UPDATE scholarship_versions v
JOIN validated c
  ON c.scholarship_id = v.scholarship_id AND c.last_imported_version = v.version
JOIN scholarships s
  ON s.scholarship_id = v.scholarship_id
LEFT JOIN scholarship_versions newer
  ON newer.scholarship_id = v.scholarship_id AND newer.version > v.version
SET v.published_date = c.published_date
WHERE v.origin = 'CRAWLER' AND v.changed_by_user_id IS NULL AND v.published_date IS NULL
  AND newer.version IS NULL AND c.published_date IS NOT NULL
  AND CAST(c.source_post_key AS BINARY) = CAST(s.source_post_key AS BINARY)
  AND CAST(c.title AS BINARY) = CAST(v.title AS BINARY)
  AND CAST(c.source_url AS BINARY) = CAST(v.source_url AS BINARY)
  AND CAST(c.source_text AS BINARY) = CAST(v.source_text AS BINARY);
