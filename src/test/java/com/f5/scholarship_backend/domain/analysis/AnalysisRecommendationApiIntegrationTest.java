package com.f5.scholarship_backend.domain.analysis;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import com.f5.scholarship_backend.domain.analysis.dto.ConditionResult;
import com.f5.scholarship_backend.domain.analysis.entity.AnalysisItem;
import com.f5.scholarship_backend.domain.analysis.entity.AnalysisJob;
import com.f5.scholarship_backend.domain.analysis.enums.AnalysisExclusionReason;
import com.f5.scholarship_backend.domain.analysis.enums.ApplicationPeriodStatus;
import com.f5.scholarship_backend.domain.analysis.enums.EvidenceStatus;
import com.f5.scholarship_backend.domain.analysis.repository.AnalysisItemRepository;
import com.f5.scholarship_backend.domain.analysis.repository.AnalysisJobRepository;
import com.f5.scholarship_backend.domain.matching.enums.EligibilityStatus;
import com.f5.scholarship_backend.domain.matching.enums.ConditionReason;
import com.f5.scholarship_backend.domain.scholarship.entity.Scholarship;
import com.f5.scholarship_backend.domain.scholarship.entity.ScholarshipCondition;
import com.f5.scholarship_backend.domain.scholarship.entity.ScholarshipVersion;
import com.f5.scholarship_backend.domain.scholarship.entity.ScholarshipNoticeClassification;
import com.f5.scholarship_backend.domain.scholarship.entity.ScholarshipNoticeType;
import com.f5.scholarship_backend.domain.scholarship.repository.ScholarshipNoticeClassificationRepository;
import com.f5.scholarship_backend.domain.scholarship.entity.UserScholarshipStateEntity;
import com.f5.scholarship_backend.domain.scholarship.enums.UserScholarshipState;
import com.f5.scholarship_backend.domain.scholarship.repository.ScholarshipRepository;
import com.f5.scholarship_backend.domain.scholarship.repository.ScholarshipConditionRepository;
import com.f5.scholarship_backend.domain.scholarship.repository.ScholarshipVersionRepository;
import com.f5.scholarship_backend.domain.scholarship.repository.UserScholarshipStateRepository;
import com.f5.scholarship_backend.domain.user.entity.User;
import com.f5.scholarship_backend.domain.user.enums.UserRole;
import com.f5.scholarship_backend.domain.user.repository.UserRepository;
import com.f5.scholarship_backend.global.security.JwtTokenProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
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
	@Autowired private ScholarshipConditionRepository conditions;
	@Autowired private AnalysisJobRepository jobs;
	@Autowired private AnalysisItemRepository analysisItems;
	@Autowired private UserScholarshipStateRepository states;
	@Autowired private JsonMapper json;
	@Autowired private ScholarshipNoticeClassificationRepository noticeClassifications;

	@AfterEach
	void cleanFixtures() {
		for (String table : List.of("notifications", "user_scholarship_states", "analysis_evidence", "analysis_items",
				"analyses", "scholarship_conditions", "version_documents", "scholarship_documents",
				"scholarship_crawl_state", "scholarship_notice_classifications", "scholarship_versions", "scholarships", "users")) {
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

	@Test
	void topRanksByStatusDeadlineAndIdAndUsesLatestVersionFields() throws Exception {
		User owner = createUser("top-owner");
		long analysisId = createCompletedAnalysis(owner);
		LocalDate today = LocalDate.now(KOREA);
		Instant end = today.plusDays(2).atTime(0, 30).atZone(KOREA).toInstant();
		long noDeadline = createScholarship("top-no-deadline", "no deadline", null, null, null);
		long earlierId = createScholarship("top-early-id", "early id", null, end, "old");
		long laterId = createScholarship("top-later-id", "old title", null, end.plusSeconds(86400), "old");
		versions.saveAndFlush(newVersion(laterId, 2, "latest title", today.minusDays(1), end, "latest period"));
		long review = createScholarship("top-review", "review", null, end.minusSeconds(86400), null);
		for (long id : List.of(noDeadline, earlierId, laterId)) {
			complete(analysisId, id, EligibilityStatus.ELIGIBLE);
		}
		complete(analysisId, review, EligibilityStatus.NEEDS_REVIEW);
		states.saveAndFlush(new UserScholarshipStateEntity(owner.getId(), laterId, UserScholarshipState.BOOKMARKED, NOW));

		mvc.perform(get(topUrl(analysisId)).header("Authorization", bearer(owner)))
				.andExpect(status().isOk())
				.andExpect(header().string("Cache-Control", "no-store"))
				.andExpect(jsonPath("$.meta.requestId").isNotEmpty())
				.andExpect(jsonPath("$.data.analysisId").value(Long.toString(analysisId)))
				.andExpect(jsonPath("$.data.profileVersion").value(1))
				.andExpect(jsonPath("$.data.items[*].scholarshipId", contains(
						Long.toString(laterId), Long.toString(earlierId), Long.toString(noDeadline))))
				.andExpect(jsonPath("$.data.items[0].scholarshipVersion").value(2))
				.andExpect(jsonPath("$.data.items[0].title").value("latest title"))
				.andExpect(jsonPath("$.data.items[0].publishedDate").value(today.minusDays(1).toString()))
				.andExpect(jsonPath("$.data.items[0].applicationStartAt", endsWith("Z")))
				.andExpect(jsonPath("$.data.items[0].applicationEndAt", endsWith("Z")))
				.andExpect(jsonPath("$.data.items[0].applicationPeriodText").value("latest period"))
				.andExpect(jsonPath("$.data.items[0].dDay").value(2))
				.andExpect(jsonPath("$.data.items[0].bookmarked").value(true))
				.andExpect(jsonPath("$.data.items[1].bookmarked").value(false))
				.andExpect(jsonPath("$.data.items[*].hidden", contains(false, false, false)))
				.andExpect(jsonPath("$.data.items[2].dDay").value(nullValue()))
				.andExpect(jsonPath("$.data.page").doesNotExist());

		mvc.perform(get(recommendationsUrl(analysisId)).header("Authorization", bearer(owner))
						.param("page", "0").param("size", "1").param("eligibilityStatus", "NEEDS_REVIEW"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.totalElements").value(1))
				.andExpect(jsonPath("$.data.items[0].scholarshipId").value(Long.toString(review)));
		mvc.perform(get(topUrl(analysisId)).header("Authorization", bearer(owner)))
				.andExpect(jsonPath("$.data.items[*].scholarshipId", contains(
						Long.toString(laterId), Long.toString(earlierId), Long.toString(noDeadline))));
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void topRanksRequiredConditionRatiosFromTheAnalyzedVersion(boolean withPriority) throws Exception {
		User owner = createUser("top-ratio-owner");
		long analysisId = createCompletedAnalysis(owner);
		Instant end = LocalDate.now(KOREA).plusDays(2).atStartOfDay(KOREA).toInstant();
		long unknown = createScholarship("top-ratio-unknown", "unknown", null, end.minusSeconds(60), null);
		long lower = createScholarship("top-ratio-lower", "lower", null, end, null);
		long higher = createScholarship("top-ratio-higher", "higher", null, end.plusSeconds(86400), null);
		long tie = createScholarship("top-ratio-tie", "tie", null, end.plusSeconds(86400), null);
		var lowerConditions = requiredConditions(lower, 1, 2);
		var higherConditions = requiredConditions(higher, 1, 4);
		var tieConditions = requiredConditions(tie, 1, 4);
		if (withPriority) {
			jdbc.update("update scholarship_conditions set priority = 1 where scholarship_id = ?", lower);
			jdbc.update("update scholarship_conditions set priority = 3 where scholarship_id = ?", higher);
			jdbc.update("update scholarship_conditions set priority = 4 where scholarship_id = ?", tie);
		}
		versions.saveAndFlush(newVersion(higher, 2, "newer", null, end.plusSeconds(86400), null));
		requiredConditions(higher, 2, 1);
		complete(analysisId, unknown, EligibilityStatus.NEEDS_REVIEW, List.of(wholeNoticeReview()));
		complete(analysisId, lower, EligibilityStatus.NEEDS_REVIEW,
				List.of(review(lowerConditions.get(0).getConditionId())));
		complete(analysisId, higher, EligibilityStatus.NEEDS_REVIEW,
				List.of(review(higherConditions.get(0).getConditionId()), wholeNoticeReview()));
		complete(analysisId, tie, EligibilityStatus.NEEDS_REVIEW,
				List.of(review(tieConditions.get(0).getConditionId())));

		mvc.perform(get(topUrl(analysisId)).header("Authorization", bearer(owner)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items[*].scholarshipId", contains(
						Long.toString(tie), Long.toString(higher), Long.toString(lower))))
				.andExpect(jsonPath("$.data.items[1].scholarshipVersion").value(2));
	}

	@Test
	void topCountsOnlyDistinctRequiredIdsAndPlacesUnknownScoreBelowZero() throws Exception {
		User owner = createUser("top-unknown-owner");
		long analysisId = createCompletedAnalysis(owner);
		Instant end = LocalDate.now(KOREA).plusDays(1).atStartOfDay(KOREA).toInstant();
		long unknown = createScholarship("top-score-unknown", "unknown", null, end, null);
		long zero = createScholarship("top-score-zero", "zero", null, end.plusSeconds(60), null);
		long half = createScholarship("top-score-half", "half", null, end.plusSeconds(120), null);
		var zeroCondition = requiredConditions(zero, 1, 1).get(0);
		var halfConditions = requiredConditions(half, 1, 2);
		var optional = new ScholarshipCondition(half, 1, "grade", "GTE", "1",
				"optional", false, null, null, null, null, null);
		conditions.saveAll(List.of(optional));
		complete(analysisId, unknown, EligibilityStatus.NEEDS_REVIEW, List.of(wholeNoticeReview()));
		complete(analysisId, zero, EligibilityStatus.NEEDS_REVIEW,
				List.of(review(zeroCondition.getConditionId())));
		complete(analysisId, half, EligibilityStatus.NEEDS_REVIEW,
				List.of(review(halfConditions.get(0).getConditionId())),
				List.of(review(halfConditions.get(0).getConditionId()),
						new ConditionResult(optional.getConditionId(), "grade", false, null, "optional", null, null,
								ConditionReason.PROFILE_VALUE_MISSING, "optional review"), wholeNoticeReview()));

		mvc.perform(get(topUrl(analysisId)).header("Authorization", bearer(owner)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items[*].scholarshipId", contains(
						Long.toString(half), Long.toString(zero), Long.toString(unknown))))
				.andExpect(jsonPath("$.data.items[0].unresolvedConditions[0].conditionId")
						.value(halfConditions.get(0).getConditionId()))
				.andExpect(jsonPath("$.data.items[0].unresolvedConditions[1].conditionId").value(nullValue()))
				.andExpect(jsonPath("$.data.items[0].unresolvedConditions.length()").value(2));
	}

	@Test
	void topExcludesOwnerHiddenAnalysisExclusionsAndIneligibleButNotOtherUsersHidden() throws Exception {
		User owner = createUser("top-exclusion-owner");
		User other = createUser("top-exclusion-other");
		long analysisId = createCompletedAnalysis(owner);
		long hidden = createScholarship("top-hidden", "hidden", null, null, null);
		long expired = createScholarship("top-expired", "expired", null, null, null);
		long ineligible = createScholarship("top-ineligible", "ineligible", null, null, null);
		long otherHidden = createScholarship("top-other-hidden", "other hidden", null, null, null);
		long eligible = createScholarship("top-eligible", "eligible", null, null, null);
		long review = createScholarship("top-exclusion-review", "review", null, null, null);
		long replacement = createScholarship("top-replacement", "replacement", null, null, null);
		for (long id : List.of(hidden, otherHidden, eligible, replacement)) {
			complete(analysisId, id, EligibilityStatus.ELIGIBLE);
		}
		complete(analysisId, ineligible, EligibilityStatus.INELIGIBLE);
		complete(analysisId, review, EligibilityStatus.NEEDS_REVIEW);
		analysisItems.saveAndFlush(new AnalysisItem(analysisId, expired, 1, "READY",
				AnalysisExclusionReason.DEADLINE_PASSED));
		states.saveAndFlush(new UserScholarshipStateEntity(owner.getId(), hidden, UserScholarshipState.HIDDEN, NOW));
		states.saveAndFlush(new UserScholarshipStateEntity(other.getId(), otherHidden, UserScholarshipState.HIDDEN, NOW));

		mvc.perform(get(topUrl(analysisId)).header("Authorization", bearer(owner)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items[*].scholarshipId", contains(
						Long.toString(replacement), Long.toString(eligible), Long.toString(otherHidden))));
	}

	@Test
	void topReturnsZeroOneOrTwoCandidatesAndChecksOwnershipAndAnalysisState() throws Exception {
		User owner = createUser("top-boundary-owner");
		User other = createUser("top-boundary-other");
		long analysisId = createCompletedAnalysis(owner);
		String url = topUrl(analysisId);
		String authorization = bearer(owner);
		mvc.perform(get(url).header("Authorization", authorization))
				.andExpect(status().isOk()).andExpect(jsonPath("$.data.items").isEmpty());
		long first = createScholarship("top-boundary-one", "one", null, null, null);
		complete(analysisId, first, EligibilityStatus.NEEDS_REVIEW);
		mvc.perform(get(url).header("Authorization", authorization))
				.andExpect(jsonPath("$.data.items[*].scholarshipId", contains(Long.toString(first))));
		long second = createScholarship("top-boundary-two", "two", null, null, null);
		complete(analysisId, second, EligibilityStatus.NEEDS_REVIEW);
		mvc.perform(get(url).header("Authorization", authorization))
				.andExpect(jsonPath("$.data.items[*].scholarshipId", contains(Long.toString(second), Long.toString(first))));
		mvc.perform(get(url).header("Authorization", bearer(other)))
				.andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
		mvc.perform(get(url))
				.andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("TOKEN_INVALID"));
		AnalysisJob queued = jobs.saveAndFlush(new AnalysisJob(owner.getId(), 1, "{}", NOW));
		mvc.perform(get(topUrl(queued.getId())).header("Authorization", authorization))
				.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ANALYSIS_NOT_COMPLETED"));
		jdbc.update("update analyses set status = 'FAILED' where analysis_id = ?", queued.getId());
		mvc.perform(get(topUrl(queued.getId())).header("Authorization", authorization))
				.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ANALYSIS_FAILED"));
	}

	@Test
	void topEndpointIsDocumentedInOpenApi() throws Exception {
		mvc.perform(get("/v3/api-docs"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.paths['/api/v1/analyses/{analysisId}/recommendations/top'].get.operationId")
						.value("getTopRecommendations"))
				.andExpect(jsonPath("$.paths['/api/v1/analyses/{analysisId}/recommendations/top'].get.security[0].bearerAuth")
						.isArray());
	}


	@Test
	void appliesLatestClassificationToCandidatesRecommendationsAndTopWhilePreservingStoredResults() throws Exception {
		User owner = createUser("classified-owner");
		long analysisId = createCompletedAnalysis(owner);
		long result = createScholarship("classified-result", "result", null, null, null);
		long other = createScholarship("classified-other", "other", null, null, null);
		long pending = createScholarship("classified-pending", "pending", null, null, null);
		long unclassified = createScholarship("classified-legacy", "unclassified", null, null, null);
		for (long id : List.of(result, other, pending, unclassified)) {
			complete(analysisId, id, EligibilityStatus.NEEDS_REVIEW);
		}
		classify(result, 1, ScholarshipNoticeType.RECRUITMENT);
		versions.saveAndFlush(newVersion(result, 2, "result released", null, null, null));
		classify(result, 2, ScholarshipNoticeType.RESULT);
		classify(other, 1, ScholarshipNoticeType.OTHER);
		classify(pending, 1, ScholarshipNoticeType.REVIEW_PENDING);
		classify(unclassified, 1, ScholarshipNoticeType.RESULT);
		versions.saveAndFlush(newVersion(unclassified, 2, "needs classification", null, null, null));

		assertThat(scholarships.findAnalysisCandidates()).extracting(ScholarshipRepository.AnalysisCandidate::getScholarshipId)
				.containsExactlyInAnyOrder(pending, unclassified);
		String authorization = bearer(owner);
		for (String sort : List.of("LATEST", "DEADLINE_ASC")) {
			mvc.perform(get(recommendationsUrl(analysisId)).header("Authorization", authorization)
							.param("sort", sort).param("eligibilityStatus", "NEEDS_REVIEW").param("size", "1"))
					.andExpect(status().isOk()).andExpect(jsonPath("$.data.totalElements").value(2))
					.andExpect(jsonPath("$.data.totalPages").value(2))
					.andExpect(jsonPath("$.data.items[0].scholarshipId").value(Long.toString(unclassified)));
		}
		mvc.perform(get(topUrl(analysisId)).header("Authorization", authorization))
				.andExpect(status().isOk()).andExpect(jsonPath("$.data.items[*].scholarshipId",
						contains(Long.toString(unclassified), Long.toString(pending))));
		assertThat(analysisItems.findEvidenceTarget(analysisId, result).orElseThrow().getScholarshipVersion()).isEqualTo(1);
		assertThat(analysisItems.count()).isEqualTo(4);
	}

	@Test
	void listsOnlyTheLatestNoticesAndAppliesOwnersHiddenFilterBeforeCounting() throws Exception {
		User owner = createUser("notices-owner");
		User otherUser = createUser("notices-other");
		LocalDate published = LocalDate.of(2026, 12, 11);
		long undated = createScholarship("notices-undated", "undated", null, null, null);
		long first = createScholarship("notices-first", "first", published, null, null);
		long second = createScholarship("notices-second", "second", published, null, null);
		long hidden = createScholarship("notices-hidden", "hidden", published.plusDays(1), null, null);
		long replaced = createScholarship("notices-replaced", "replaced", published.plusDays(1), null, null);
		for (long id : List.of(undated, first, second, hidden, replaced)) {
			classify(id, 1, ScholarshipNoticeType.RESULT);
		}
		versions.saveAndFlush(newVersion(replaced, 2, "operational notice", published, null, null));
		classify(replaced, 2, ScholarshipNoticeType.OTHER);
		states.saveAndFlush(new UserScholarshipStateEntity(owner.getId(), hidden, UserScholarshipState.HIDDEN, NOW));
		states.saveAndFlush(new UserScholarshipStateEntity(otherUser.getId(), second, UserScholarshipState.HIDDEN, NOW));

		String url = "/api/v1/scholarship-notices";
		String auth = bearer(owner);
		mvc.perform(get(url).header("Authorization", auth).param("noticeType", "RESULT").param("size", "2"))
				.andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
				.andExpect(jsonPath("$.data.totalElements").value(3)).andExpect(jsonPath("$.data.totalPages").value(2))
				.andExpect(jsonPath("$.data.items[*].scholarshipId", contains(Long.toString(second), Long.toString(first))))
				.andExpect(jsonPath("$.data.items[0].noticeType").value("RESULT"))
				.andExpect(jsonPath("$.data.items[0].publishedDate").value(published.toString()))
				.andExpect(jsonPath("$.meta.requestId").isString());
		mvc.perform(get(url).header("Authorization", auth).param("noticeType", "RESULT").param("size", "2").param("page", "1"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.data.items[0].scholarshipId").value(Long.toString(undated)))
				.andExpect(jsonPath("$.data.items[0].publishedDate").value(nullValue()));
		mvc.perform(get(url).header("Authorization", auth).param("noticeType", "OTHER"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.data.totalElements").value(1))
				.andExpect(jsonPath("$.data.items[0].scholarshipId").value(Long.toString(replaced)))
				.andExpect(jsonPath("$.data.items[0].title").value("operational notice"))
				.andExpect(jsonPath("$.data.items[0].sourceUrl").value("https://example.test/" + replaced + "/2"))
				.andExpect(jsonPath("$.data.items[0].scholarshipVersion").value(2));
		mvc.perform(get(url).header("Authorization", auth).param("noticeType", "OTHER")
						.param("page", Integer.toString(Integer.MAX_VALUE)))
				.andExpect(status().isOk()).andExpect(jsonPath("$.data.items").isEmpty());
		mvc.perform(get(url).param("noticeType", "OTHER")).andExpect(status().isUnauthorized());
		for (String[] invalid : new String[][] {{"noticeType", "REVIEW_PENDING"}, {"noticeType", "UNKNOWN"},
				{"page", "-1"}, {"size", "101"}}) {
			var request = get(url).header("Authorization", auth);
			if (!invalid[0].equals("noticeType")) {
				request.param("noticeType", "OTHER");
			}
			mvc.perform(request.param(invalid[0], invalid[1])).andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
		}
	}

	private void classify(long id, int version, ScholarshipNoticeType type) {
		var source = versions.findById(new ScholarshipVersion.Key(id, version)).orElseThrow();
		noticeClassifications.saveAndFlush(new ScholarshipNoticeClassification(source, type,
				ScholarshipNoticeClassification.Source.REVIEWED, "OPERATOR_REVIEW", NOW));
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
		complete(analysisId, scholarshipId, status, List.of());
	}

	private void complete(long analysisId, long scholarshipId, EligibilityStatus status, List<ConditionResult> unresolved) {
		complete(analysisId, scholarshipId, status, List.of(), unresolved);
	}

	private void complete(long analysisId, long scholarshipId, EligibilityStatus status,
			List<ConditionResult> unmet, List<ConditionResult> unresolved) {
		var item = new AnalysisItem(analysisId, scholarshipId, 1, "READY", null);
		item.complete(status, status == EligibilityStatus.ELIGIBLE ? ApplicationPeriodStatus.OPEN
				: ApplicationPeriodStatus.UNKNOWN, status == EligibilityStatus.ELIGIBLE ? null : "period review",
				"[\"reason\"]", json.writeValueAsString(unmet), json.writeValueAsString(unresolved),
				EvidenceStatus.UNAVAILABLE, NOW);
		analysisItems.saveAndFlush(item);
	}

	private List<ScholarshipCondition> requiredConditions(long scholarshipId, int version, int count) {
		var result = new ArrayList<ScholarshipCondition>();
		for (int index = 0; index < count; index++) {
			result.add(new ScholarshipCondition(scholarshipId, version, "grade", "GTE", "1",
					"grade", true, null, null, null, null, null));
		}
		conditions.saveAll(result);
		return result;
	}

	private static ConditionResult review(String conditionId) {
		return new ConditionResult(conditionId, "grade", true, null, "grade", null, null,
				ConditionReason.PROFILE_VALUE_MISSING, "review");
	}

	private static ConditionResult wholeNoticeReview() {
		return new ConditionResult(null, "other", true, null, "review", null, null,
				ConditionReason.REQUIREMENTS_INCOMPLETE, "review");
	}

	private static String recommendationsUrl(long analysisId) {
		return "/api/v1/analyses/" + analysisId + "/recommendations";
	}

	private static String topUrl(long analysisId) {
		return recommendationsUrl(analysisId) + "/top";
	}

	private String bearer(User user) {
		return "Bearer " + tokens.createAccessToken(user.getId().toString(), user.getRole());
	}
}
