package com.f5.scholarship_backend.domain.analysis;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import com.f5.scholarship_backend.domain.analysis.entity.AnalysisItem;
import com.f5.scholarship_backend.domain.analysis.entity.AnalysisJob;
import com.f5.scholarship_backend.domain.analysis.enums.AnalysisExclusionReason;
import com.f5.scholarship_backend.domain.analysis.enums.ApplicationPeriodStatus;
import com.f5.scholarship_backend.domain.analysis.enums.EvidenceStatus;
import com.f5.scholarship_backend.domain.analysis.repository.AnalysisItemRepository;
import com.f5.scholarship_backend.domain.analysis.repository.AnalysisJobRepository;
import com.f5.scholarship_backend.domain.matching.enums.EligibilityStatus;
import com.f5.scholarship_backend.domain.scholarship.entity.Scholarship;
import com.f5.scholarship_backend.domain.scholarship.entity.ScholarshipVersion;
import com.f5.scholarship_backend.domain.scholarship.entity.UserScholarshipStateEntity;
import com.f5.scholarship_backend.domain.scholarship.enums.UserScholarshipState;
import com.f5.scholarship_backend.domain.scholarship.repository.ScholarshipRepository;
import com.f5.scholarship_backend.domain.scholarship.repository.ScholarshipVersionRepository;
import com.f5.scholarship_backend.domain.scholarship.repository.UserScholarshipStateRepository;
import com.f5.scholarship_backend.domain.user.entity.User;
import com.f5.scholarship_backend.domain.user.enums.UserRole;
import com.f5.scholarship_backend.domain.user.repository.UserRepository;
import com.f5.scholarship_backend.global.security.JwtTokenProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:analysisRecommendationApiTest")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AnalysisRecommendationApiIntegrationTest {
	private static final ZoneId KOREA = ZoneId.of("Asia/Seoul");
	private static final Instant NOW = Instant.now();

	@Autowired private MockMvc mvc;
	@Autowired private JwtTokenProvider tokens;
	@Autowired private JdbcTemplate jdbc;
	@Autowired private UserRepository users;
	@Autowired private ScholarshipRepository scholarships;
	@Autowired private ScholarshipVersionRepository versions;
	@Autowired private AnalysisJobRepository jobs;
	@Autowired private AnalysisItemRepository analysisItems;
	@Autowired private UserScholarshipStateRepository states;

	@AfterEach
	void cleanFixtures() {
		for (String table : List.of("notifications", "user_scholarship_states", "analysis_evidence", "analysis_items",
				"analyses", "scholarship_conditions", "version_documents", "scholarship_documents",
				"scholarship_crawl_state", "scholarship_versions", "scholarships", "users")) {
			jdbc.update("delete from " + table);
		}
	}

	@Test
	void returnsLatestVersionWithDocumentedSortingPaginationAndKstDday() throws Exception {
		User owner = createUser("list-owner");
		long analysisId = createCompletedAnalysis(owner);
		LocalDate today = LocalDate.now(KOREA);
		Instant earlyDeadline = today.plusDays(1).atTime(23, 59).atZone(KOREA).toInstant();
		Instant laterDeadline = today.plusDays(3).atTime(0, 1).atZone(KOREA).toInstant();

		long noDeadline = createScholarship("list-no-deadline", "old-title", today.minusDays(10), null, "rolling");
		versions.saveAndFlush(newVersion(noDeadline, 2, "latest-title", today.minusDays(1), null, "unknown"));
		long later = createScholarship("list-later", "later", today.minusDays(2), laterDeadline, "later");
		long early = createScholarship("list-early", "early", today, earlyDeadline, "early");
		complete(analysisId, noDeadline, EligibilityStatus.ELIGIBLE);
		complete(analysisId, later, EligibilityStatus.INELIGIBLE);
		complete(analysisId, early, EligibilityStatus.NEEDS_REVIEW);

		String url = recommendationsUrl(analysisId);
		String authorization = bearer(owner);
		mvc.perform(get(url).header("Authorization", authorization))
				.andExpect(status().isOk())
				.andExpect(header().string("Cache-Control", "no-store"))
				.andExpect(jsonPath("$.data.items[*].scholarshipId", contains(
						Long.toString(early), Long.toString(noDeadline), Long.toString(later))))
				.andExpect(jsonPath("$.data.items[0].publishedDate").value(today.toString()))
				.andExpect(jsonPath("$.data.items[0].applicationStartAt", endsWith("Z")))
				.andExpect(jsonPath("$.data.items[0].applicationEndAt", endsWith("Z")))
				.andExpect(jsonPath("$.data.items[0].dDay").value(1))
				.andExpect(jsonPath("$.data.items[0].bookmarked").value(false))
				.andExpect(jsonPath("$.data.items[0].hidden").value(false))
				.andExpect(jsonPath("$.data.items[1].title").value("latest-title"))
				.andExpect(jsonPath("$.data.items[1].scholarshipVersion").value(2))
				.andExpect(jsonPath("$.data.items[1].applicationEndAt").value(nullValue()))
				.andExpect(jsonPath("$.data.items[1].dDay").value(nullValue()));

		mvc.perform(get(url).header("Authorization", authorization).param("sort", "DEADLINE_ASC"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items[*].scholarshipId", contains(
						Long.toString(early), Long.toString(later), Long.toString(noDeadline))));
		mvc.perform(get(url).header("Authorization", authorization).param("page", "1").param("size", "1"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items[*].scholarshipId", contains(Long.toString(noDeadline))))
				.andExpect(jsonPath("$.data.totalElements").value(3))
				.andExpect(jsonPath("$.data.totalPages").value(3));
		mvc.perform(get(url).header("Authorization", authorization).param("page", "3").param("size", "1"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.data.items").isEmpty());
		mvc.perform(get(url).header("Authorization", authorization).param("size", "100"))
				.andExpect(status().isOk());

		for (String[] invalid : new String[][] {{"page", "-1"}, {"size", "0"}, {"size", "101"},
				{"page", "not-a-number"}, {"size", "not-a-number"}, {"sort", "OLDEST"}}) {
			mvc.perform(get(url).header("Authorization", authorization).param(invalid[0], invalid[1]))
					.andExpect(status().isBadRequest())
					.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
					.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
		}
	}

	@Test
	void excludesOnlyTheOwnersHiddenStateAndKeepsBookmarks() throws Exception {
		User owner = createUser("state-owner");
		User other = createUser("state-other");
		long analysisId = createCompletedAnalysis(owner);
		long hidden = createScholarship("state-hidden", "hidden", null, null, null);
		long otherHidden = createScholarship("state-other-hidden", "other-hidden", null, null, null);
		long bookmarked = createScholarship("state-bookmarked", "bookmarked", null, null, null);
		long plain = createScholarship("state-plain", "plain", null, null, null);
		for (long scholarshipId : List.of(hidden, otherHidden, bookmarked, plain)) {
			complete(analysisId, scholarshipId, EligibilityStatus.ELIGIBLE);
		}
		states.saveAndFlush(new UserScholarshipStateEntity(owner.getId(), hidden, UserScholarshipState.HIDDEN, NOW));
		states.saveAndFlush(new UserScholarshipStateEntity(other.getId(), otherHidden, UserScholarshipState.HIDDEN, NOW));
		states.saveAndFlush(new UserScholarshipStateEntity(owner.getId(), bookmarked,
				UserScholarshipState.BOOKMARKED, NOW));

		mvc.perform(get(recommendationsUrl(analysisId)).header("Authorization", bearer(owner)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.totalElements").value(3))
				.andExpect(jsonPath("$.data.items[?(@.scholarshipId == '%s')]".formatted(hidden)).isEmpty())
				.andExpect(jsonPath("$.data.items[?(@.scholarshipId == '%s')]".formatted(otherHidden)).isNotEmpty())
				.andExpect(jsonPath("$.data.items[?(@.scholarshipId == '%s')].bookmarked".formatted(bookmarked))
						.value(contains(true)))
				.andExpect(jsonPath("$.data.items[*].hidden", contains(false, false, false)));
	}

	@Test
	void reusesRecommendationApiForKstCalendarItemsAndExclusions() throws Exception {
		User owner = createUser("calendar-owner");
		long analysisId = createCompletedAnalysis(owner);
		Instant deadline = LocalDate.now(KOREA).plusDays(2).atStartOfDay(KOREA).toInstant();
		long eligible = createScholarship("calendar-eligible", "eligible", null, deadline, "two-days");
		long needsReview = createScholarship("calendar-review", "review", null, deadline.plusSeconds(3600), "two-days");
		long ineligible = createScholarship("calendar-ineligible", "ineligible", null,
				deadline.plusSeconds(7200), "two-days");
		long noDeadline = createScholarship("calendar-no-deadline", "no-deadline", null, null, "rolling");
		long hidden = createScholarship("calendar-hidden", "hidden", null, deadline, "two-days");
		long expired = createScholarship("calendar-expired", "expired", null, deadline, "two-days");
		complete(analysisId, eligible, EligibilityStatus.ELIGIBLE);
		complete(analysisId, needsReview, EligibilityStatus.NEEDS_REVIEW);
		complete(analysisId, ineligible, EligibilityStatus.INELIGIBLE);
		complete(analysisId, noDeadline, EligibilityStatus.ELIGIBLE);
		complete(analysisId, hidden, EligibilityStatus.ELIGIBLE);
		analysisItems.saveAndFlush(new AnalysisItem(analysisId, expired, 1, "READY",
				AnalysisExclusionReason.DEADLINE_PASSED));
		states.saveAndFlush(new UserScholarshipStateEntity(owner.getId(), hidden, UserScholarshipState.HIDDEN, NOW));

		String url = recommendationsUrl(analysisId);
		String authorization = bearer(owner);
		mvc.perform(get(url).header("Authorization", authorization).param("size", "100"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.totalElements").value(4))
				.andExpect(jsonPath("$.data.items[?(@.scholarshipId == '%s')]".formatted(hidden)).isEmpty())
				.andExpect(jsonPath("$.data.items[?(@.scholarshipId == '%s')]".formatted(expired)).isEmpty());
		mvc.perform(get(url).header("Authorization", authorization).param("eligibilityStatus", "ELIGIBLE")
					.param("size", "100"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.totalElements").value(2))
				.andExpect(jsonPath("$.data.items[?(@.scholarshipId == '%s')].dDay".formatted(eligible))
						.value(contains(2)))
				.andExpect(jsonPath("$.data.items[?(@.scholarshipId == '%s')].dDay".formatted(noDeadline))
						.value(contains(nullValue())))
				.andExpect(jsonPath("$.data.items[?(@.scholarshipId == '%s')].applicationPeriodText".formatted(noDeadline))
						.value(contains("rolling")));
		mvc.perform(get(url).header("Authorization", authorization).param("eligibilityStatus", "NEEDS_REVIEW")
					.param("size", "100"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.data.totalElements").value(1));
		mvc.perform(get(url).header("Authorization", authorization).param("size", "101"))
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
	}

	private User createUser(String suffix) {
		return users.saveAndFlush(User.create(suffix + "@gachon.ac.kr", "hash", UserRole.USER, suffix, NOW, false));
	}

	private long createCompletedAnalysis(User owner) {
		AnalysisJob job = jobs.saveAndFlush(new AnalysisJob(owner.getId(), 1, "{}", NOW));
		jdbc.update("update analyses set status = 'COMPLETED', completed_at = ? where analysis_id = ?", NOW, job.getId());
		return job.getId();
	}

	private long createScholarship(String key, String title, LocalDate publishedDate, Instant endAt, String periodText) {
		long scholarshipId = scholarships.saveAndFlush(new Scholarship(key, NOW)).getId();
		versions.saveAndFlush(newVersion(scholarshipId, 1, title, publishedDate, endAt, periodText));
		return scholarshipId;
	}

	private ScholarshipVersion newVersion(long scholarshipId, int version, String title,
			LocalDate publishedDate, Instant endAt, String periodText) {
		var result = new ScholarshipVersion(scholarshipId, version, title,
				"https://example.test/" + scholarshipId + "/" + version, "source", "[]", publishedDate,
				NOW.plusSeconds(version));
		result.recordApplicationPeriod(endAt == null ? null : endAt.minusSeconds(86400), endAt, periodText);
		return result;
	}

	private void complete(long analysisId, long scholarshipId, EligibilityStatus status) {
		var item = new AnalysisItem(analysisId, scholarshipId, 1, "READY", null);
		item.complete(status, status == EligibilityStatus.ELIGIBLE ? ApplicationPeriodStatus.OPEN
				: ApplicationPeriodStatus.UNKNOWN, status == EligibilityStatus.ELIGIBLE ? null : "period review",
				"[\"reason\"]", "[]", "[]", EvidenceStatus.UNAVAILABLE, NOW);
		analysisItems.saveAndFlush(item);
	}

	private static String recommendationsUrl(long analysisId) {
		return "/api/v1/analyses/" + analysisId + "/recommendations";
	}

	private String bearer(User user) {
		return "Bearer " + tokens.createAccessToken(user.getId().toString(), user.getRole());
	}
}

