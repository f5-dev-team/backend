package com.f5.scholarship_backend.domain.notification;

import java.net.URI;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.List;
import com.f5.scholarship_backend.domain.crawl.model.CrawledPost;
import com.f5.scholarship_backend.domain.crawl.service.LeaseManager;
import com.f5.scholarship_backend.domain.crawl.service.ScholarshipCollector;
import com.f5.scholarship_backend.domain.document.enums.OriginalFileType;
import com.f5.scholarship_backend.domain.document.model.StoredAttachment;
import com.f5.scholarship_backend.domain.notification.service.DeadlineNotificationJob;
import com.f5.scholarship_backend.domain.notification.service.NotificationGenerationService;
import com.f5.scholarship_backend.domain.scholarship.entity.Scholarship;
import com.f5.scholarship_backend.domain.scholarship.entity.ScholarshipVersion;
import com.f5.scholarship_backend.domain.scholarship.repository.ScholarshipRepository;
import com.f5.scholarship_backend.domain.scholarship.repository.ScholarshipVersionRepository;
import com.f5.scholarship_backend.domain.user.entity.User;
import com.f5.scholarship_backend.domain.user.repository.UserRepository;
import java.time.Instant;
import com.f5.scholarship_backend.domain.user.enums.UserRole;
import com.f5.scholarship_backend.global.security.JwtTokenProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:notificationTest")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class NotificationApiIntegrationTest {
	private static final String PATH = "/api/v1/users/me/notifications";
	private static final Instant CREATED = Instant.parse("2026-11-20T09:00:00Z");

	@Autowired private MockMvc mvc;
	@Autowired private JwtTokenProvider tokens;
	@Autowired private JdbcTemplate jdbc;
	@Autowired private UserRepository users;
	@Autowired private ScholarshipRepository scholarships;
	@Autowired private ScholarshipVersionRepository versions;
	@Autowired private ScholarshipCollector collector;
	@Autowired private LeaseManager leases;
	@Autowired private NotificationGenerationService generation;
	@MockitoSpyBean private Clock clock;

	@AfterEach
	void clearFixtures() {
		for (String table : List.of("notifications", "version_documents", "scholarship_documents",
				"scholarship_crawl_state", "scholarship_versions", "scholarships", "users")) {
			jdbc.update("delete from " + table);
		}
	}

	@Test
	void filtersByTokenOwnerAndPaginatesWithStableOrdering() throws Exception {
		insert(1, 20, 100, "NEW_SCHOLARSHIP", null, CREATED);
		insert(2, 20, 101, "DEADLINE_APPROACHING", null, CREATED.plusSeconds(1));
		insert(3, 20, 102, "ELIGIBLE_SCHOLARSHIP", 50L, CREATED.plusSeconds(1));
		insert(4, 21, 103, "NEW_SCHOLARSHIP", null, CREATED.plusSeconds(2));

		String owner = token("20", UserRole.USER);
		mvc.perform(get(PATH).header("Authorization", owner).param("size", "2").param("userId", "21"))
				.andExpect(status().isOk())
				.andExpect(header().string("Cache-Control", "no-store"))
				.andExpect(jsonPath("$.meta.requestId").isString())
				.andExpect(jsonPath("$.data.totalElements").value(3))
				.andExpect(jsonPath("$.data.totalPages").value(2))
				.andExpect(jsonPath("$.data.page").value(0))
				.andExpect(jsonPath("$.data.size").value(2))
				.andExpect(jsonPath("$.data.items[0].notificationId").value("3"))
				.andExpect(jsonPath("$.data.items[0].type").value("ELIGIBLE_SCHOLARSHIP"))
				.andExpect(jsonPath("$.data.items[0].message").value("테스트 알림 3"))
				.andExpect(jsonPath("$.data.items[0].scholarshipId").value("102"))
				.andExpect(jsonPath("$.data.items[0].analysisId").value("50"))
				.andExpect(jsonPath("$.data.items[0].createdAt").value(CREATED.plusSeconds(1).toString()))
				.andExpect(jsonPath("$.data.items[1].notificationId").value("2"))
				.andExpect(jsonPath("$.data.items[1].analysisId").value(nullValue()))
				.andExpect(jsonPath("$.data.items[0].eventKey").doesNotExist())
				.andExpect(jsonPath("$.data.items[0].userId").doesNotExist());
		mvc.perform(get(PATH).header("Authorization", owner).param("page", "1").param("size", "2"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.data.items[0].notificationId").value("1"));
		mvc.perform(get(PATH).header("Authorization", owner).param("page", Integer.toString(Integer.MAX_VALUE)))
				.andExpect(status().isOk()).andExpect(jsonPath("$.data.items").isEmpty())
				.andExpect(jsonPath("$.data.totalElements").value(3));
		mvc.perform(get(PATH).header("Authorization", token("21", UserRole.USER)))
				.andExpect(status().isOk()).andExpect(jsonPath("$.data.items.length()").value(1))
				.andExpect(jsonPath("$.data.items[0].notificationId").value("4"));
	}

	@Test
	void enforcesStudentAccessAndValidatesPaging() throws Exception {
		mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
		mvc.perform(get(PATH).header("Authorization", token("20", UserRole.ADMIN))).andExpect(status().isForbidden());
		mvc.perform(get(PATH).header("Authorization", token("bad-id", UserRole.USER))).andExpect(status().isUnauthorized());
		String student = token("20", UserRole.USER);
		mvc.perform(get(PATH).header("Authorization", student)).andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items").isEmpty()).andExpect(jsonPath("$.data.size").value(20))
				.andExpect(jsonPath("$.data.totalPages").value(0));
		mvc.perform(get(PATH).header("Authorization", student).param("page", "-1")).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
		mvc.perform(get(PATH).header("Authorization", student).param("size", "101")).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
	}

	@Test
	void notifiesOnlyConsentingStudentsOnTheFirstSuccessfulCrawl() throws Exception {
		long student = account("student", UserRole.USER, true);
		account("opt-out", UserRole.USER, false);
		account("admin", UserRole.ADMIN, true);
		var owner = leases.acquire();
		assertThat(owner).isNotNull();
		try {
			var url = URI.create("https://example.test/new");
			var post = new CrawledPost("new", url, "신규 장학 공고", "<p>본문</p>", null, List.of());
			var attachmentUrl = url.resolve("/notice.pdf");
			var limited = new CrawledPost("limited", url, "원문만 보존", "<p>본문</p>", null,
					List.of(new CrawledPost.Attachment("notice.pdf", attachmentUrl)));
			collector.preserveNewSource(limited, owner);
			assertThat(countNotifications()).isZero();
			assertThat(collector.collect(post, owner)).isEqualTo("COLLECTED");
			assertThat(collector.collect(post, owner)).isEqualTo("SKIPPED");
			assertThat(collector.collect(new CrawledPost("new", url, "수정 공고", "<p>수정</p>", null, List.of()), owner))
					.isEqualTo("COLLECTED");
			assertThat(countNotifications()).isEqualTo(1);
			mvc.perform(get(PATH).header("Authorization", token(Long.toString(student), UserRole.USER)))
					.andExpect(status().isOk()).andExpect(jsonPath("$.data.items[0].type").value("NEW_SCHOLARSHIP"))
					.andExpect(jsonPath("$.data.items[0].message").value("신규 장학 공고가 등록됐습니다. 신규 장학 공고"));

			var stored = new StoredAttachment("notice.pdf", attachmentUrl, OriginalFileType.PDF,
					"a".repeat(64), 100, "test-bucket", "test/notice.pdf", null);
			assertThat(collector.collect(limited, List.of(stored), owner)).isEqualTo("COLLECTED");
			assertThat(collector.collect(limited, List.of(stored), owner)).isEqualTo("SKIPPED");
			assertThat(countNotifications()).isEqualTo(2);
		} finally {
			leases.release(owner);
		}
	}

	@Test
	void scansOnlyCurrentOpenDeadlinesAndCreatesOneNotificationPerDeadline() {
		long student = account("deadline-opt-in", UserRole.USER, true);
		account("deadline-opt-out", UserRole.USER, false);
		var cutoff = CREATED.plusSeconds(72 * 3600);
		long boundary = createScholarship("boundary", cutoff);
		createScholarship("expired", CREATED);
		createScholarship("outside", cutoff.plusSeconds(1));
		createScholarship("unknown", null);
		long notOpen = createScholarship("not-open", cutoff);
		jdbc.update("update scholarship_versions set application_start_at = ? where scholarship_id = ?",
				Timestamp.from(CREATED.plusSeconds(1)), notOpen);
		long old = createScholarship("past-version-only", cutoff);
		versions.save(new ScholarshipVersion(old, 2, "최신 공고", "https://example.test/notice", "본문", null, CREATED));

		doReturn(CREATED).when(clock).instant();
		var job = new DeadlineNotificationJob(versions, generation, Clock.fixed(CREATED, ZoneOffset.UTC), 72);
		job.run();
		job.run();
		assertThat(countNotifications()).isEqualTo(1);
		assertThat(jdbc.queryForObject("select scholarship_id from notifications where user_id = ?", Long.class, student))
				.isEqualTo(boundary);

		jdbc.update("update scholarship_versions set application_end_at = ? where scholarship_id = ?",
				Timestamp.from(cutoff.minusSeconds(1)), boundary);
		job.run();
		assertThat(countNotifications()).isEqualTo(2);
	}

	@Test
	void rechecksDeadlineAndUsesTheProcessingTimeAfterCandidateSelection() {
		account("deadline-delayed", UserRole.USER, true);
		var window = Duration.ofHours(72);
		var processingTime = CREATED.plusSeconds(2);
		long expired = createScholarship("expired-during-scan", CREATED.plusSeconds(1));
		long open = createScholarship("still-open", CREATED.plus(window));
		assertThat(versions.findDeadlineNotificationCandidates(CREATED, CREATED.plus(window)))
				.contains(expired, open);

		doReturn(processingTime).when(clock).instant();
		generation.recordDeadline(expired, window);
		generation.recordDeadline(open, window);
		assertThat(countNotifications()).isEqualTo(1);
		assertThat(jdbc.queryForObject("select created_at from notifications where scholarship_id = ?", Timestamp.class, open).toLocalDateTime())
				.isEqualTo(processingTime.atOffset(ZoneOffset.UTC).toLocalDateTime());
	}

	private long account(String name, UserRole role, boolean subscribe) {
		return users.save(User.create(name + "@example.test", "hash", role, name, CREATED, subscribe)).getId();
	}

	private long createScholarship(String key, Instant deadline) {
		long id = scholarships.save(new Scholarship(key, CREATED)).getId();
		versions.save(new ScholarshipVersion(id, 1, key, "https://example.test/notice", "본문", null, CREATED));
		if (deadline != null) {
			jdbc.update("update scholarship_versions set application_end_at = ? where scholarship_id = ?",
					Timestamp.from(deadline), id);
		}
		return id;
	}

	private long countNotifications() {
		return jdbc.queryForObject("select count(*) from notifications", Long.class);
	}

	private void insert(long id, long user, long scholarship, String type, Long analysis, Instant created) {
		jdbc.update("""
				insert into notifications (notification_id, user_id, scholarship_id, analysis_id, type, message, event_key, created_at)
				values (?, ?, ?, ?, ?, ?, ?, ?)
				""", id, user, scholarship, analysis, type, "테스트 알림 " + id, "test:" + id, Timestamp.from(created));
	}

	private String token(String id, UserRole role) {
		return "Bearer " + tokens.createAccessToken(id, role);
	}
}
