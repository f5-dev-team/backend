package com.f5.scholarship_backend.domain.crawl;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfEnvironmentVariable(named = "PUBLISHED_DATE_MYSQL_URL", matches = ".+")
class PublishedDateBackfillMySqlTest {
	private static final String MIGRATION = "/db/migration/V5__add_scholarship_published_date.sql";

	@Test
	void backfillsOnlyVerifiedCrawlerVersionsAndIsSafeToRerun() throws SQLException, IOException {
		String url = System.getenv("PUBLISHED_DATE_MYSQL_URL");
		String username = System.getenv("PUBLISHED_DATE_MYSQL_USER");
		String password = System.getenv("PUBLISHED_DATE_MYSQL_PASSWORD");
		String schema = "published_date_test_" + UUID.randomUUID().toString().replace("-", "");

		try (var connection = DriverManager.getConnection(url, username, password);
				var sql = connection.createStatement()) {
			sql.execute("CREATE DATABASE " + schema + " CHARACTER SET utf8mb4");
			try {
				Flyway.configure().dataSource(url, username, password).defaultSchema(schema).target("4").load().migrate();
				try (var fixtureConnection = DriverManager.getConnection(url, username, password)) {
					fixtureConnection.setCatalog(schema);
					try (var fixtureSql = fixtureConnection.createStatement()) {
						seedCandidates(fixtureSql);

						Flyway.configure().dataSource(url, username, password).defaultSchema(schema).target("5").load().migrate();

						// Exactly two fixtures should be filled. The shared RDS audit counted 55 candidates,
						// and the production applied count must be measured separately after deployment.
						assertThat(publishedDates(fixtureSql)).containsExactly("1:2:2024-02-29", "2:1:2022-08-24");

						fixtureSql.executeUpdate("UPDATE scholarship_versions SET published_date = '2020-01-01' WHERE scholarship_id = 10");
						fixtureSql.executeUpdate("""
								UPDATE scholarship_crawl_state SET candidate_payload = JSON_SET(candidate_payload,
								    '$.publishedDate', '2026-12-08') WHERE scholarship_id = 10
								""");
						assertThat(fixtureSql.executeUpdate(backfillStatement())).isZero();
						assertThat(publishedDates(fixtureSql)).containsExactly("1:2:2024-02-29", "2:1:2022-08-24", "10:1:2020-01-01");
					}
				}
			} finally {
				sql.execute("DROP DATABASE " + schema);
			}
		}
	}

	private static void seedCandidates(Statement sql) throws SQLException {
		sql.executeUpdate("""
				INSERT INTO scholarships (scholarship_id, source_site, source_post_key, collected_at, status_updated_at)
				VALUES (1,'GACHON_KOR','k1',NOW(),NOW()),(2,'GACHON_KOR','k2',NOW(),NOW()),
				       (3,'GACHON_KOR','k3',NOW(),NOW()),(4,'GACHON_KOR','k4',NOW(),NOW()),
				       (5,'GACHON_KOR','k5',NOW(),NOW()),(6,'GACHON_KOR','k6',NOW(),NOW()),
				       (7,'GACHON_KOR','k7',NOW(),NOW()),(8,'GACHON_KOR','k8',NOW(),NOW()),
				       (9,'GACHON_KOR','k9',NOW(),NOW()),(10,'GACHON_KOR','k10',NOW(),NOW()),
				       (11,'GACHON_KOR','k11',NOW(),NOW()),(12,'GACHON_KOR','k12',NOW(),NOW())
				""");
		sql.executeUpdate("""
				INSERT INTO scholarship_versions (scholarship_id, version, title, source_url, source_text, origin, created_at)
				SELECT scholarship_id, 1, 'notice', 'https://example.test/notice', 'body',
				       IF(scholarship_id = 9, 'UNKNOWN', 'CRAWLER'), NOW()
				FROM scholarships
				""");
		sql.executeUpdate("""
				INSERT INTO scholarship_versions (scholarship_id, version, title, source_url, source_text, origin, created_at)
				VALUES (1,2,'notice','https://example.test/notice','body','CRAWLER',NOW()),
				       (7,2,'edited','https://example.test/notice','body','ADMIN',NOW())
				""");
		// Cases: nested/flat success, invalid leap date, invalid day, review hold, fingerprint mismatch,
		// newer version, missing imported version, UNKNOWN origin, null date, malformed JSON, source mismatch.
		sql.executeUpdate("""
				INSERT INTO scholarship_crawl_state
				    (scholarship_id, last_source_fingerprint, last_imported_version, candidate_payload,
				     candidate_fingerprint, requires_review, observed_at)
				SELECT scholarship_id, 'matched', IF(scholarship_id IN (1,8), 2, 1),
				       CASE WHEN scholarship_id = 1 THEN JSON_OBJECT('post',
				                   JSON_OBJECT('postKey',source_post_key,'title','notice','sourceUrl','https://example.test/notice',
				                               'bodyHtml','body','publishedDate','2024-02-29'))
				            WHEN scholarship_id = 11 THEN '{bad'
				            ELSE JSON_OBJECT('postKey',source_post_key,'title','notice','sourceUrl','https://example.test/notice',
				                             'bodyHtml',IF(scholarship_id = 12,'different','body'),
				                             'publishedDate',CASE scholarship_id WHEN 3 THEN '2023-02-29'
				                                                                 WHEN 4 THEN '2023-02-30'
				                                                                 WHEN 10 THEN NULL
				                                                                 ELSE '2022-08-24' END)
				       END, IF(scholarship_id = 6,'different','matched'), scholarship_id = 5, NOW()
				FROM scholarships
				""");
	}

	private static List<String> publishedDates(Statement sql) throws SQLException {
		var dates = new ArrayList<String>();
		try (var rows = sql.executeQuery("""
				SELECT CONCAT(scholarship_id, ':', version, ':', published_date)
				FROM scholarship_versions WHERE published_date IS NOT NULL ORDER BY scholarship_id, version
				""")) {
			while (rows.next()) {
				dates.add(rows.getString(1));
			}
		}
		return dates;
	}

	private static String backfillStatement() throws IOException {
		try (var resource = PublishedDateBackfillMySqlTest.class.getResourceAsStream(MIGRATION)) {
			assertThat(resource).isNotNull();
			String sql = new String(resource.readAllBytes(), StandardCharsets.UTF_8);
			int updateStart = sql.indexOf("WITH safe_payloads");
			assertThat(updateStart).isGreaterThan(0);
			return sql.substring(updateStart).strip();
		}
	}
}
