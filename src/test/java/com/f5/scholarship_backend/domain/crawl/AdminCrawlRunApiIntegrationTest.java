package com.f5.scholarship_backend.domain.crawl;

import java.time.Instant;
import java.util.ArrayList;
import com.f5.scholarship_backend.domain.crawl.entity.CrawlError;
import com.f5.scholarship_backend.domain.crawl.entity.CrawlRun;
import com.f5.scholarship_backend.domain.crawl.repository.CrawlErrorRepository;
import com.f5.scholarship_backend.domain.crawl.repository.CrawlRunRepository;
import com.f5.scholarship_backend.domain.user.enums.UserRole;
import com.f5.scholarship_backend.global.security.JwtTokenProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:adminCrawlRunTest")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AdminCrawlRunApiIntegrationTest {
	private static final String ROOT = "/api/v1/admin/crawl-runs";
	private static final String BOARD_URL = "https://example.test/notices";
	private static final Instant START = Instant.parse("2026-11-20T09:00:00Z");

	@Autowired private MockMvc mvc;
	@Autowired private JwtTokenProvider tokens;
	@Autowired private CrawlRunRepository runs;
	@Autowired private CrawlErrorRepository errors;

	@AfterEach
	void cleanFixtures() {
		errors.deleteAllInBatch();
		runs.deleteAllInBatch();
	}

	@Test
	void listsNewestRunsWithStablePaginationAndStatusFiltering() throws Exception {
		var completed = new CrawlRun(BOARD_URL, "req-succeeded", START);
		completed.discover(2);
		completed.record("COLLECTED");
		completed.record("SKIPPED");
		completed.finish(false, START.plusSeconds(60));
		long succeeded = runs.save(completed).getId();
		long running = runs.save(new CrawlRun(BOARD_URL, "req-running", START)).getId();
		var olderFailure = new CrawlRun(BOARD_URL, "req-failed", START.minusSeconds(60));
		olderFailure.finish(true, START);
		runs.save(olderFailure);
		var admin = token(UserRole.ADMIN);

		mvc.perform(get(ROOT).param("size", "1").header("Authorization", admin))
				.andExpect(status().isOk())
				.andExpect(header().string("Cache-Control", "no-store"))
				.andExpect(jsonPath("$.meta.requestId").isString())
				.andExpect(jsonPath("$.data.items[0].requestId").value("req-running"))
				.andExpect(jsonPath("$.data.items[0].crawlRunId").value(Long.toString(running)))
				.andExpect(jsonPath("$.data.items[0].status").value("RUNNING"))
				.andExpect(jsonPath("$.data.items[0].finishedAt").value(nullValue()))
				.andExpect(jsonPath("$.data.totalElements").value(3))
				.andExpect(jsonPath("$.data.totalPages").value(3));
		mvc.perform(get(ROOT).param("page", "1").param("size", "1").header("Authorization", admin))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items[0].crawlRunId").value(Long.toString(succeeded)))
				.andExpect(jsonPath("$.data.items[0].discoveredCount").value(2))
				.andExpect(jsonPath("$.data.items[0].collectedCount").value(1))
				.andExpect(jsonPath("$.data.items[0].skippedCount").value(1));
		mvc.perform(get(ROOT).param("status", "FAILED").header("Authorization", admin))
				.andExpect(status().isOk()).andExpect(jsonPath("$.data.totalElements").value(1))
				.andExpect(jsonPath("$.data.items[0].status").value("FAILED"))
				.andExpect(jsonPath("$.data.items[0].failedCount").value(0));
		mvc.perform(get(ROOT).param("page", Integer.toString(Integer.MAX_VALUE)).header("Authorization", admin))
				.andExpect(status().isOk()).andExpect(jsonPath("$.data.items").isEmpty())
				.andExpect(jsonPath("$.data.totalElements").value(3));
		mvc.perform(get(ROOT).param("status", "PARTIAL_FAILED").header("Authorization", admin))
				.andExpect(status().isOk()).andExpect(jsonPath("$.data.items").isEmpty())
				.andExpect(jsonPath("$.data.totalPages").value(0));
	}

	@Test
	void limitsOrderedErrorsToTheRequestedRunAndReturnsItsTraceId() throws Exception {
		var run = new CrawlRun(BOARD_URL, "req-crawl-trace", START);
		run.discover(1);
		run.record("FAILED");
		run.finish(true, START.plusSeconds(200));
		long id = runs.save(run).getId();
		long other = runs.save(new CrawlRun(BOARD_URL, "req-different-run", START)).getId();
		var summaries = new ArrayList<CrawlError>();
		for (int i = 2; i <= 100; i++) {
			summaries.add(new CrawlError(id, "STORAGE_FAILED", BOARD_URL + "/" + i, START.plusSeconds(i)));
		}
		summaries.add(new CrawlError(id, "CRAWL_FETCH_FAILED", null, START.plusSeconds(1)));
		summaries.add(new CrawlError(id, "DOCUMENT_FETCH_FAILED", BOARD_URL + "/second", START.plusSeconds(1)));
		summaries.add(new CrawlError(other, "CRAWL_FETCH_FAILED", BOARD_URL + "/other", START));
		errors.saveAll(summaries);

		mvc.perform(get(ROOT + "/" + id).header("Authorization", token(UserRole.ADMIN)))
				.andExpect(status().isOk())
				.andExpect(header().string("Cache-Control", "no-store"))
				.andExpect(jsonPath("$.data.crawlRunId").value(Long.toString(id)))
				.andExpect(jsonPath("$.data.sourceUrl").value(BOARD_URL))
				.andExpect(jsonPath("$.data.failedCount").value(1))
				.andExpect(jsonPath("$.data.errorCount").value(101))
				.andExpect(jsonPath("$.data.errorsTruncated").value(true))
				.andExpect(jsonPath("$.data.errors.length()").value(100))
				.andExpect(jsonPath("$.data.errors[0].code").value("CRAWL_FETCH_FAILED"))
				.andExpect(jsonPath("$.data.errors[0].sourceUrl").value(nullValue()))
				.andExpect(jsonPath("$.data.errors[0].occurredAt").value(START.plusSeconds(1).toString()))
				.andExpect(jsonPath("$.data.requestId").value("req-crawl-trace"))
				.andExpect(jsonPath("$.data.errors[0].requestId").value("req-crawl-trace"))
				.andExpect(jsonPath("$.data.errors[1].sourceUrl").value(BOARD_URL + "/second"))
				.andExpect(jsonPath("$.data.errors[1].message").value("첨부파일 수집을 완료하지 못했습니다."))
				.andExpect(jsonPath("$.data.errors[99].sourceUrl").value(BOARD_URL + "/99"));
	}

	@Test
	void enforcesAdminAccessAndValidatesParameters() throws Exception {
		long id = runs.save(new CrawlRun(BOARD_URL, "req-running", START)).getId();
		for (String path : new String[] {ROOT, ROOT + "/" + id}) {
			mvc.perform(get(path)).andExpect(status().isUnauthorized());
			mvc.perform(get(path).header("Authorization", token(UserRole.USER))).andExpect(status().isForbidden());
		}
		var admin = token(UserRole.ADMIN);
		mvc.perform(get(ROOT + "/" + id).header("Authorization", admin)).andExpect(status().isOk())
				.andExpect(jsonPath("$.data.errors").isEmpty()).andExpect(jsonPath("$.data.errorCount").value(0))
				.andExpect(jsonPath("$.data.errorsTruncated").value(false))
				.andExpect(jsonPath("$.data.requestId").value("req-running"))
				.andExpect(jsonPath("$.meta.requestId").isString())
				.andExpect(result -> jsonPath("$.meta.requestId")
						.value(result.getResponse().getHeader("X-Request-Id")).match(result));
		for (String missing : new String[] {"0", "not-an-id", Long.toString(Long.MAX_VALUE)}) {
			mvc.perform(get(ROOT + "/" + missing).header("Authorization", admin)).andExpect(status().isNotFound())
					.andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
		}
		mvc.perform(get(ROOT).param("size", "101").header("Authorization", admin)).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
		mvc.perform(get(ROOT).param("status", "UNKNOWN").header("Authorization", admin)).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
	}

	private String token(UserRole role) {
		return "Bearer " + tokens.createAccessToken("1", role);
	}
}
