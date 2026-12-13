package com.f5.scholarship_backend.domain.analysis.service;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import com.f5.scholarship_backend.domain.analysis.dto.ConditionResult;
import com.f5.scholarship_backend.domain.analysis.enums.AnalysisStatus;
import com.f5.scholarship_backend.domain.document.entity.ScholarshipDocument;
import com.f5.scholarship_backend.domain.document.entity.VersionDocument;
import com.f5.scholarship_backend.domain.document.enums.OriginalFileType;
import com.f5.scholarship_backend.domain.document.model.StoredAttachment;
import com.f5.scholarship_backend.domain.document.repository.ScholarshipDocumentRepository;
import com.f5.scholarship_backend.domain.document.repository.VersionDocumentRepository;
import com.f5.scholarship_backend.domain.matching.enums.ConditionReason;
import com.f5.scholarship_backend.domain.scholarship.entity.Scholarship;
import com.f5.scholarship_backend.domain.scholarship.entity.ScholarshipVersion;
import com.f5.scholarship_backend.domain.scholarship.repository.ScholarshipRepository;
import com.f5.scholarship_backend.domain.scholarship.repository.ScholarshipVersionRepository;
import com.f5.scholarship_backend.domain.student.dto.StudentProfileSaveRequest;
import com.f5.scholarship_backend.domain.student.service.StudentProfileService;
import com.f5.scholarship_backend.domain.user.entity.User;
import com.f5.scholarship_backend.domain.user.enums.UserRole;
import com.f5.scholarship_backend.domain.user.repository.UserRepository;
import com.f5.scholarship_backend.global.security.JwtTokenProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
		"spring.datasource.url=jdbc:h2:mem:analysisWorkerTest",
		"analysis.worker.enabled=false",
		"student-profile.department-max-grades.CS=4"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@ExtendWith(OutputCaptureExtension.class)
class AnalysisWorkerIntegrationTest {
	private static final String PROFILE = """
			{"departmentCode":"CS","grade":3,"enrollmentStatus":"ENROLLED","cumulativeGpa":3.30,
			"previousSemesterGpa":null,"incomeAssessment":null,"specialEligibility":null,
			"volunteerMinutes":750,"birthDate":"2004-06-01","residence":null,"gender":null}
			""";

	@Autowired private MockMvc mockMvc;
	@Autowired private JwtTokenProvider tokens;
	@Autowired private AnalysisService analyses;
	@Autowired private AnalysisWorker worker;
	@Autowired private AnalysisExecution execution;
	@MockitoSpyBean private ConditionRag rag;
	@Autowired private StudentProfileService profiles;
	@Autowired private ScholarshipRepository scholarships;
	@Autowired private ScholarshipVersionRepository versions;
	@Autowired private UserRepository users;
	@Autowired private ScholarshipDocumentRepository documents;
	@Autowired private VersionDocumentRepository versionDocuments;
	@Autowired private JdbcTemplate jdbc;
	@Autowired private JsonMapper json;
	@Autowired private Clock clock;
	private String userId;

	@BeforeEach
	void saveProfile() {
		var account = users.save(User.create("test-" + UUID.randomUUID() + "@example.test", "test-hash",
				UserRole.USER, "테스트", clock.instant(), false));
		userId = account.getId().toString();
		profiles.save(userId, json.readValue(PROFILE, StudentProfileSaveRequest.class));
	}

	@AfterEach
	void cleanFixtures() {
		for (String table : List.of("notifications", "analysis_evidence", "analysis_items", "analyses", "version_documents",
				"scholarship_documents", "scholarship_conditions", "scholarship_versions",
				"scholarships", "student_profiles", "users")) {
			jdbc.update("delete from " + table);
		}
	}

	@ParameterizedTest
	@org.junit.jupiter.params.provider.CsvSource(textBlock = """
			KOREAN, KOREAN, true, ELIGIBLE
			FOREIGNER, FOREIGNER, true, ELIGIBLE
			KOREAN, FOREIGNER, true, INELIGIBLE
			FOREIGNER, KOREAN, true, INELIGIBLE
			, FOREIGNER, true, NEEDS_REVIEW
			KOREAN, FOREIGNER, false, ELIGIBLE
			""")
	void evaluatesNationalityFromSavedStudentProfile(String nationality, String expected, boolean required,
			String expectedStatus) {
		var request = (tools.jackson.databind.node.ObjectNode) json.readTree(PROFILE);
		if (nationality != null) {
			request.put("nationalityType", nationality);
		}
		var profile = profiles.save(userId, json.readValue(json.writeValueAsString(request), StudentProfileSaveRequest.class));
		long scholarship = addScholarship("nationality", "READY");
		addCondition(scholarship, 1, "grade", "GTE", "2", "", true);
		addCondition(scholarship, 1, "nationalityType", "EQ", json.writeValueAsString(expected), "", required);

		long id = Long.parseLong(analyses.create(userId, profile.profile().version()).analysisId());
		assertThat(worker.runNext()).isTrue();

		assertThat(queryResult(id, scholarship, "eligibility_status")).isEqualTo(expectedStatus);
		switch (expectedStatus) {
			case "INELIGIBLE" -> assertThat(queryResult(id, scholarship, "unmet_conditions"))
					.contains("nationalityType", "CONDITION_NOT_MET");
			case "NEEDS_REVIEW" -> assertThat(queryResult(id, scholarship, "unresolved_conditions"))
					.contains("nationalityType", "PROFILE_VALUE_MISSING");
			default -> { }
		}
	}

	@ParameterizedTest
	@org.junit.jupiter.params.provider.CsvSource(textBlock = """
			ENROLLED, KOREAN, ELIGIBLE, ELIGIBLE
			ON_LEAVE, KOREAN, ELIGIBLE, ELIGIBLE
			GRADUATED, KOREAN, ELIGIBLE, ELIGIBLE
			OTHER, KOREAN, NEEDS_REVIEW, NEEDS_REVIEW
			ENROLLED, FOREIGNER, ELIGIBLE, INELIGIBLE
			ENROLLED, , ELIGIBLE, NEEDS_REVIEW
			""")
	void evaluatesVerifiedEnrollmentAndNationalityStatements(String enrollment, String nationality,
			String enrollmentResult, String combinedResult) {
		var request = (tools.jackson.databind.node.ObjectNode) json.readTree(PROFILE);
		request.put("enrollmentStatus", enrollment);
		if (nationality != null) {
			request.put("nationalityType", nationality);
		}
		var profile = profiles.save(userId, json.readValue(json.writeValueAsString(request), StudentProfileSaveRequest.class));
		String enrollmentText = "대학 재학생, 휴학생, 졸업예정자 또는 졸업생이어야 한다";
		String combinedText = "대한민국 국적의 대학 재학생·휴학생·졸업예정자 및 졸업생(전공 무관)";
		long enrollmentOnly = addTextNotice("enrollment-only", "enrollmentStatus", enrollmentText, enrollmentText);
		long combined = addTextNotice("nationality-and-enrollment", "enrollmentStatus", combinedText, combinedText);
		long exception = addTextNotice("enrollment-with-exception", "enrollmentStatus", enrollmentText,
				enrollmentText + ". 다만 휴학생은 제외한다.");
		long explicitExclusion = addTextNotice("explicit-enrollment-exclusion", "enrollmentStatus", enrollmentText,
				enrollmentText + ". 휴학생은 지원 대상에서 제외한다.");
		long unverified = addTextNotice("unverified-enrollment", "enrollmentStatus", combinedText, "지원 안내");

		long id = Long.parseLong(analyses.create(userId, profile.profile().version()).analysisId());
		assertThat(worker.runNext()).isTrue();

		assertThat(queryResult(id, enrollmentOnly, "eligibility_status")).isEqualTo(enrollmentResult);
		assertThat(queryResult(id, combined, "eligibility_status")).isEqualTo(combinedResult);
		assertThat(queryResult(id, exception, "eligibility_status")).isEqualTo("NEEDS_REVIEW");
		assertThat(queryResult(id, explicitExclusion, "eligibility_status")).isEqualTo("NEEDS_REVIEW");
		assertThat(queryResult(id, unverified, "eligibility_status")).isEqualTo("NEEDS_REVIEW");

		if ("FOREIGNER".equals(nationality)) {
			var finding = json.readTree(queryResult(id, combined, "unmet_conditions")).get(0);
			assertThat(finding.path("actualValue").asString()).isEqualTo(enrollment);
			assertThat(finding.path("message").asString()).contains("대한민국 국적자만");
		} else if (nationality == null) {
			var finding = json.readTree(queryResult(id, combined, "unresolved_conditions")).get(0);
			assertThat(finding.path("actualValue").asString()).isEqualTo(enrollment);
			assertThat(finding.path("message").asString()).contains("학생의 국적 정보가 필요합니다");
		}
	}

	@ParameterizedTest
	@org.junit.jupiter.params.provider.CsvSource(textBlock = """
			KOREAN, ENROLLED, ELIGIBLE,
			FOREIGNER, ENROLLED, INELIGIBLE, CONDITION_NOT_MET
			, ENROLLED, NEEDS_REVIEW, PROFILE_VALUE_MISSING
			KOREAN, OTHER, NEEDS_REVIEW, PROFILE_VALUE_MISSING
			""")
	void evaluatesNotice30QuotesAcrossBodyAndAttachment(String nationality, String enrollment,
			String expectedStatus, String expectedReason) {
		var request = (tools.jackson.databind.node.ObjectNode) json.readTree(PROFILE);
		request.put("enrollmentStatus", enrollment);
		if (nationality != null) {
			request.put("nationalityType", nationality);
		}
		var profile = profiles.save(userId, json.readValue(json.writeValueAsString(request), StudentProfileSaveRequest.class));
		String bodyQuote = "대한민국 국적의대학 재학생·휴학생·졸업예정자 및 졸업생 (전공 무관)";
		String attachmentQuote = "대한민국 국적의 대학 재학생·휴학생·졸업예정자 및 졸업생(전공 무관)";
		long matching = addTextNotice("notice-30", "department", bodyQuote, "지원 자격: " + bodyQuote + ".");
		String bodyCondition = addCondition(matching, 1, "enrollmentStatus", "TEXT", null, bodyQuote, true);
		String attachmentCondition = addCondition(matching, 1, "enrollmentStatus", "TEXT", null, attachmentQuote, true);
		jdbc.update("update scholarship_conditions set source_document_id = ? where condition_id = ?",
				addDocument(matching, 1, "선발 안내.pdf", OriginalFileType.PDF, "a"), attachmentCondition);

		long attachmentOnly = addTextNotice("notice-30-attachment-only", "department", bodyQuote, "별도 안내");
		String unverified = addCondition(attachmentOnly, 1, "enrollmentStatus", "TEXT", null, attachmentQuote, true);
		jdbc.update("update scholarship_conditions set source_document_id = ? where condition_id = ?",
				addDocument(attachmentOnly, 1, "첨부만 있는 안내.pdf", OriginalFileType.PDF, "b"), unverified);

		long id = Long.parseLong(analyses.create(userId, profile.profile().version()).analysisId());
		assertThat(worker.runNext()).isTrue();

		assertThat(queryResult(id, matching, "eligibility_status")).isEqualTo(expectedStatus);
		assertThat(queryResult(id, attachmentOnly, "eligibility_status")).isEqualTo("NEEDS_REVIEW");
		assertThat(queryResult(id, attachmentOnly, "unresolved_conditions")).contains(unverified, "UNSUPPORTED_RULE");
		assertThat(queryResult(id, matching, "unresolved_conditions")).doesNotContain("department", "UNSUPPORTED_RULE");
		if (!"ELIGIBLE".equals(expectedStatus)) {
			var column = "INELIGIBLE".equals(expectedStatus) ? "unmet_conditions" : "unresolved_conditions";
			assertThat(queryResult(id, matching, column)).contains(bodyCondition, attachmentCondition, expectedReason);
		}
	}

	@Test
	void treatsVerifiedUnrestrictedMajorAsSatisfiedWithoutCompletingAnOtherwiseEmptyNotice() {
		String quote = "전공은 무관하다";
		long unrestricted = addTextNotice("unrestricted-major", "department", quote, "지원 자격: " + quote + ".");
		addCondition(unrestricted, 1, "grade", "GTE", "2", "", true);
		long noOtherCriteria = addTextNotice("only-unrestricted-major", "department", quote, quote);
		long clipped = addTextNotice("clipped-major", "department", quote, "추천자는 " + quote + ".");
		addCondition(clipped, 1, "grade", "GTE", "2", "", true);

		long id = startAnalysis();
		assertThat(worker.runNext()).isTrue();

		assertThat(queryResult(id, unrestricted, "eligibility_status")).isEqualTo("ELIGIBLE");
		assertThat(queryResult(id, noOtherCriteria, "unresolved_conditions")).contains("REQUIREMENTS_INCOMPLETE");
		assertThat(queryResult(id, clipped, "unresolved_conditions")).contains("UNSUPPORTED_RULE");
		assertThat(jdbc.queryForObject(
				"select explanation from analysis_evidence where analysis_id = ? and scholarship_id = ?", String.class,
				id, unrestricted)).isEqualTo("공고에 전공 제한이 없습니다.");
	}

	private long addTextNotice(String key, String field, String quote, String body) {
		long scholarship = addScholarship(key, "READY");
		jdbc.update("update scholarship_versions set source_text = ? where scholarship_id = ? and version = 1",
				body, scholarship);
		addCondition(scholarship, 1, field, "TEXT", null, quote, true);
		return scholarship;
	}

	@ParameterizedTest
	@org.junit.jupiter.params.provider.CsvSource(textBlock = """
			[글로벌] [글로벌] 합성 공고, CS, true, ELIGIBLE, ,
			[메디컬] 합성 공고, CS, true, INELIGIBLE, CONDITION_NOT_MET,
			[글로벌] 합성 공고, NURSING, true, INELIGIBLE, CONDITION_NOT_MET,
			[메디컬] 합성 공고, NURSING, true, ELIGIBLE, ,
			[공통] 합성 공고, CS, true, ELIGIBLE, ,
			합성 [글로벌] 공고 [글로벌], CS, true, ELIGIBLE, , 학생 소속 글로벌캠퍼스가 공고의 캠퍼스 조건을 충족합니다.
			합성 공고 [메디컬], CS, true, INELIGIBLE, CONDITION_NOT_MET,
			합성 공고, CS, true, ELIGIBLE, ,
			[메디컬] 합성 공고, , true, NEEDS_REVIEW, PROFILE_VALUE_MISSING,
			[공통] 합성 공고 [메디컬], CS, true, NEEDS_REVIEW, UNSUPPORTED_RULE, 공고 제목의 캠퍼스 태그 [공통] [메디컬]가 서로 다릅니다. 학생 소속은 글로벌캠퍼스입니다. 지원 대상 확인이 필요합니다.
			[글로벌] 합성 공고 [메디컬], , true, NEEDS_REVIEW, UNSUPPORTED_RULE, 공고 제목의 캠퍼스 태그 [글로벌] [메디컬]가 서로 다릅니다. 학생의 소속 캠퍼스를 확인할 수 없습니다. 지원 대상 확인이 필요합니다.
			[글로벌] 합성 공고, CS, false, NEEDS_REVIEW, ,
			""")
	void evaluatesPinnedTitleCampusAndReturnsThePersistedReason(String title, String department, boolean hasCondition,
			String expectedStatus, String expectedReason, String expectedMessage) {
		String departmentValue = department == null ? "null" : "\"" + department + "\"";
		var profile = profiles.save(userId, json.readValue(PROFILE.replace("\"CS\"", departmentValue),
				StudentProfileSaveRequest.class));
		long scholarship = addScholarship("campus", "READY");
		jdbc.update("update scholarship_versions set title = ? where scholarship_id = ? and version = 1", title, scholarship);
		if (hasCondition) {
			addCondition(scholarship, 1, "grade", "GTE", "2", "", true);
		}

		String analysisId = analyses.create(userId, profile.profile().version()).analysisId();
		addVersion(scholarship, 2);
		assertThat(worker.runNext()).isTrue();

		var recommendation = analyses.findRecommendations(userId, analysisId, 0, 20, null).items().get(0);
		assertThat(recommendation.scholarshipVersion()).isEqualTo(2);
		assertThat(recommendation.eligibilityStatus().name()).isEqualTo(expectedStatus);
		var findings = java.util.stream.Stream.concat(recommendation.unmetConditions().stream(),
				recommendation.unresolvedConditions().stream()).filter(item -> "campus".equals(item.field())).toList();
		if (expectedReason != null) {
			assertThat(findings).singleElement().satisfies(item -> {
				assertThat(item.reasonCode().name()).isEqualTo(expectedReason);
				assertThat(recommendation.reasons()).contains(item.message());
			});
		} else {
			assertThat(findings).isEmpty();
		}
		if (expectedMessage != null) {
			assertThat(recommendation.reasons()).contains(expectedMessage);
		}
		assertThat(analyses.findEvidence(userId, analysisId, Long.toString(scholarship)).reasons())
				.isEqualTo(recommendation.reasons());
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void completesFromPinnedVersionsAndPersistsAllOutcomeTypes(boolean withPriority) {
		long eligible = addScholarship("eligible", "READY");
		addCondition(eligible, 1, "grade", "IN", "[2,3]", "", true);
		addCondition(eligible, 1, "enrollmentStatus", "EQ", "\"ENROLLED\"", "", true);
		addCondition(eligible, 1, "cumulativeGpa", "GTE", "3.30", "전체평점 3.30 이상(4.5 만점)", true);
		long ineligible = addScholarship("ineligible", "READY");
		addCondition(ineligible, 1, "cumulativeGpa", "GTE", "3.50", "전체평점 3.50 이상(4.5 만점)", true);
		addCondition(ineligible, 1, "other", "TEXT", null, "학과장 추천 필요", true);
		long needsReview = addScholarship("needs-review", "READY");
		addCondition(needsReview, 1, "previousSemesterGpa", "GTE", "3.00", "직전학기 3.00 이상(4.5 기준)", true);
		addCondition(needsReview, 1, "cumulativeGpa", "GTE", "4.00", "4.00 이상(4.3 만점)", true);
		long empty = addScholarship("empty", "READY");
		long pending = addScholarship("pending", "PENDING");
		if (withPriority) {
			jdbc.update("update scholarship_conditions set priority = 1");
		}

		long id = startAnalysis();
		profiles.save(userId, json.readValue(PROFILE.replace("\"grade\":3", "\"grade\":1"), StudentProfileSaveRequest.class));
		addVersion(eligible, 2);
		addCondition(eligible, 2, "grade", "GTE", "4", "", true);
		jdbc.update("update scholarships set processing_status = 'FAILED' where scholarship_id = ?", eligible);

		assertThat(worker.runNext()).isTrue();
		var status = analyses.findStatus(userId, Long.toString(id));
		assertThat(status.status()).isEqualTo(AnalysisStatus.COMPLETED);
		assertThat(status.processedCount()).isEqualTo(4);
		assertThat(status.excludedCount()).isEqualTo(1);
		assertThat(status.startedAt()).isNotNull();
		assertThat(status.completedAt()).isAfterOrEqualTo(status.startedAt());
		assertThat(queryResult(id, eligible, "eligibility_status")).isEqualTo("ELIGIBLE");
		assertThat(queryResult(id, ineligible, "eligibility_status")).isEqualTo("INELIGIBLE");
		assertThat(queryResult(id, needsReview, "eligibility_status")).isEqualTo("NEEDS_REVIEW");
		assertThat(queryResult(id, pending, "eligibility_status")).isNull();
		assertThat(queryResult(id, eligible, "application_period_status")).isEqualTo("OPEN");
		assertThat(queryResult(id, eligible, "evidence_status")).isEqualTo("UNAVAILABLE");

		var unmet = json.readTree(queryResult(id, ineligible, "unmet_conditions")).get(0);
		assertThat(unmet.path("gap").decimalValue()).isEqualByComparingTo("0.20");
		assertThat(unmet.path("reasonCode").asString()).isEqualTo("CONDITION_NOT_MET");
		var unresolved = json.readTree(queryResult(id, ineligible, "unresolved_conditions")).get(0);
		assertThat(unresolved.path("reasonCode").asString()).isEqualTo("UNSUPPORTED_RULE");
		var uncertain = json.readTree(queryResult(id, empty, "unresolved_conditions")).get(0);
		assertThat(uncertain.path("conditionId").isNull()).isTrue();
		assertThat(uncertain.path("reasonCode").asString()).isEqualTo("REQUIREMENTS_INCOMPLETE");
	}

	@Test
	void notifiesConsentingOwnerOnlyForCompletedEligibleItems() throws Exception {
		jdbc.update("update users set notification_agreed = 1 where user_id = ?", Long.valueOf(userId));
		long eligible = addScholarship("notify-eligible", "READY");
		addCondition(eligible, 1, "grade", "EQ", "3", "", true);
		long ineligible = addScholarship("notify-ineligible", "READY");
		addCondition(ineligible, 1, "grade", "EQ", "2", "", true);
		long unresolved = addScholarship("notify-unresolved", "READY");
		addCondition(unresolved, 1, "other", "TEXT", null, "", true);
		long id = startAnalysis();

		assertThat(worker.runNext()).isTrue();
		execution.execute(id);
		jdbc.update("update users set notification_agreed = 0 where user_id = ?", Long.valueOf(userId));
		startAnalysis();
		assertThat(worker.runNext()).isTrue();

		mockMvc.perform(get("/api/v1/users/me/notifications").header("Authorization", authorization(userId, UserRole.USER)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items.length()").value(1))
				.andExpect(jsonPath("$.data.items[0].type").value("ELIGIBLE_SCHOLARSHIP"))
				.andExpect(jsonPath("$.data.items[0].analysisId").value(Long.toString(id)))
				.andExpect(jsonPath("$.data.items[0].scholarshipId").value(Long.toString(eligible)));
	}

	@Test
	void onlyOneWorkerClaimsAJobAndZeroTargetsCanComplete() throws Exception {
		long id = startAnalysis();
		var start = new CountDownLatch(1);
		var pool = Executors.newFixedThreadPool(2);
		try {
			var first = pool.submit(() -> { start.await(); return execution.claimNext(); });
			var second = pool.submit(() -> { start.await(); return execution.claimNext(); });
			start.countDown();
			var claims = List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS));
			assertThat(claims.stream().flatMap(java.util.Optional::stream)).containsExactly(id);
		} finally {
			pool.shutdownNow();
		}
		assertThat(analyses.findStatus(userId, Long.toString(id)).status()).isEqualTo(AnalysisStatus.RUNNING);
		execution.execute(id);
		execution.execute(id);
		assertThat(worker.runNext()).isFalse();
		var status = analyses.findStatus(userId, Long.toString(id));
		assertThat(status.status()).isEqualTo(AnalysisStatus.COMPLETED);
		assertThat(status.processedCount()).isZero();
	}

	@Test
	void rollsBackAllItemsAndPublishesFailureWhenARequiredVersionIsMissing() {
		long first = addScholarship("valid", "READY");
		addCondition(first, 1, "grade", "EQ", "3", "3학년 학생", true);
		setSourceText(first, "3학년 학생");
		long missing = addScholarship("missing", "READY");
		long id = startAnalysis();

		// Simulate a persistence failure after the first item has been evaluated.
		jdbc.update("delete from scholarship_versions where scholarship_id = ?", missing);
		assertThat(worker.runNext()).isTrue();
		var status = analyses.findStatus(userId, Long.toString(id));
		assertThat(status.status()).isEqualTo(AnalysisStatus.FAILED);
		assertThat(status.processedCount()).isZero();
		assertThat(status.failure().code()).isEqualTo("ANALYSIS_PROCESSING_FAILED");
		assertThat(status.completedAt()).isNotNull();
		assertThat(queryResult(id, first, "eligibility_status")).isNull();
		assertThat(jdbc.queryForObject("select count(*) from analysis_evidence where analysis_id = ?", Long.class, id))
				.isZero();
		assertThat(jdbc.queryForObject("select failure_message from analyses where analysis_id = ?", String.class, id))
				.isNotBlank();
	}

	@Test
	void logsFailureOriginWithoutIncludingSnapshotOrExceptionMessages(CapturedOutput output) {
		long scholarship = addScholarship("logs", "READY");
		long invalid = startAnalysis();
		long missing = startAnalysis();
		jdbc.update("update analyses set profile_snapshot = ? FORMAT JSON where analysis_id = ?",
				"[\"SYNTHETIC_PROFILE_CONTENT\"]", invalid);

		assertThat(worker.runNext()).isTrue();
		jdbc.update("delete from scholarship_versions where scholarship_id = ?", scholarship);
		assertThat(worker.runNext()).isTrue();

		var invalidStatus = analyses.findStatus(userId, Long.toString(invalid));
		var missingStatus = analyses.findStatus(userId, Long.toString(missing));
		assertThat(invalidStatus.status()).isEqualTo(AnalysisStatus.FAILED);
		assertThat(missingStatus.status()).isEqualTo(AnalysisStatus.FAILED);
		assertThat(invalidStatus.failure()).isEqualTo(missingStatus.failure());
		assertThat(output.getAll()).doesNotContain("SYNTHETIC_PROFILE_CONTENT",
				"Invalid analysis profile snapshot", "Analysis target version is missing");
		var origins = Pattern.compile("exceptionType=java\\.lang\\.IllegalStateException, origin="
				+ "[^\\r\\n]*AnalysisExecution\\.execute\\(AnalysisExecution\\.java:(\\d+)\\)")
				.matcher(output.getAll()).results().map(match -> match.group(1)).toList();
		assertThat(origins).hasSize(2).doesNotHaveDuplicates();
	}

	@Test
	void requiresAnUnambiguousScaleLinkedToTheExpectedGpaAndOperator() {
		List<GpaCase> cases = List.of(
				new GpaCase("conflicting", "GTE", "3.0",
						"4.0점 만점 기준 3.0 이상. 성적표에 4.5점 만점 환산 점수도 기재.", "NEEDS_REVIEW"),
				new GpaCase("four-point-threshold", "GTE", "4.0", "4.0 이상(4.5 만점)", "INELIGIBLE"),
				new GpaCase("four-three-threshold", "GTE", "4.3", "4.3 이상(4.5 만점)", "INELIGIBLE"),
				new GpaCase("prefix", "GTE", "3.30", "4.5점 만점 기준 평점 3.3 이상", "ELIGIBLE"),
				new GpaCase("expanded-prefix", "GTE", "3.30", "4.5점 만점 기준으로 전체 성적이 3.3 이상인 학생", "ELIGIBLE"),
				new GpaCase("compound-alternative", "GTE", "3.0", "평점 3.0 이상(4.5 만점) 또는 지도교수 추천", "NEEDS_REVIEW"),
				new GpaCase("percentile", "GTE", "3.0", "평점 3.0 이상(4.5 만점) 또는 백분위 80점 이상", "NEEDS_REVIEW"),
				new GpaCase("upper-bound", "LTE", "3.30", "3.3 이하(4.5 만점)", "ELIGIBLE"),
				new GpaCase("unrelated-note", "GTE", "3.0", "평점 3.0 이상. 성적표에 4.5점 만점 환산 점수 기재.", "NEEDS_REVIEW"),
				new GpaCase("parenthesized-note", "GTE", "3.0",
						"평점 3.0 이상(4.5점 만점 환산 점수도 기재)", "NEEDS_REVIEW"),
				new GpaCase("mismatched-value", "GTE", "3.0", "3.5 이상(4.5 만점)", "NEEDS_REVIEW"),
				new GpaCase("mismatched-operator", "GTE", "3.0", "3.0 이하(4.5 만점)", "NEEDS_REVIEW"),
				new GpaCase("ratio-minimum", "GTE", "3.30", "전체 성적평점이 3.3/4.5 이상인 학생", "ELIGIBLE"),
				new GpaCase("ratio-upper-bound", "LTE", "3.30", "3.3 / 4.50 이하", "ELIGIBLE"),
				new GpaCase("ratio-other-scale", "GTE", "3.5", "전체 평점 3.5/4 이상", "NEEDS_REVIEW"),
				new GpaCase("ratio-value-mismatch", "GTE", "3.0", "전체 평점 3.3/4.5 이상", "NEEDS_REVIEW"),
				new GpaCase("ratio-direction-mismatch", "GTE", "3.3", "전체 평점 3.3/4.5 이하", "NEEDS_REVIEW"),
				new GpaCase("explicit-primary-ratio-alternate", "GTE", "3.3",
						"전체 평점 3.3 이상(4.5 만점 기준) (3.15/4.3 이상)", "ELIGIBLE"),
				new GpaCase("explicit-prefix-ratio-alternate", "GTE", "3.5",
						"4.5 만점 기준 전체 평점 3.5 이상 (3.34/4.3 이상)", "INELIGIBLE"),
				new GpaCase("ratio-primary-ratio-alternate", "GTE", "3.3",
						"전체 평점 3.3/4.5 이상 (3.15/4.3 이상)", "ELIGIBLE"),
				new GpaCase("explicit-primary-conflicting-ratio", "GTE", "3.3",
						"전체 평점 3.3 이상(4.5 만점 기준) (3.6/4.5 이상)", "NEEDS_REVIEW"),
				new GpaCase("other-ratio-primary-four-five-alternate", "GTE", "3.3",
						"전체 평점 3.15/4.3 이상 (4.5 만점 기준 3.3 이상)", "NEEDS_REVIEW"),
				new GpaCase("ratio-conflict", "GTE", "3.3", "전체 평점 3.3/4.5 이상 (4.5 만점 기준 3.6 이상)", "NEEDS_REVIEW"),
				new GpaCase("ratio-alternative", "GTE", "3.3", "전체 평점 3.3/4.5 이상 또는 지도교수 추천", "NEEDS_REVIEW"),
				new GpaCase("ratio-period-mismatch", "GTE", "3.3", "직전학기 3.3/4.5 이상", "NEEDS_REVIEW"),
				new GpaCase("other-scale", "GTE", "3.0", "3.0 이상(5점 만점)", "NEEDS_REVIEW"));
		var targets = new LinkedHashMap<Long, GpaCase>();
		for (var testCase : cases) {
			long scholarship = addScholarship(testCase.key(), "READY");
			addCondition(scholarship, 1, "cumulativeGpa", testCase.operator(), testCase.threshold(), testCase.quote(), true);
			targets.put(scholarship, testCase);
		}

		long id = startAnalysis();
		assertThat(worker.runNext()).isTrue();
		assertThat(analyses.findStatus(userId, Long.toString(id)).processedCount()).isEqualTo(cases.size());
		targets.forEach((scholarship, testCase) -> assertThat(queryResult(id, scholarship, "eligibility_status"))
				.as(testCase.key()).isEqualTo(testCase.expectedStatus()));
	}

	@Test
	void comparesSlashGpaAtTheBoundaryAndRequiresExplicitPreviousSemesterScope() {
		long cumulative = addScholarship("gpa-asaan-ratio", "READY");
		addCondition(cumulative, 1, "cumulativeGpa", "GTE", "3.7",
				"성적 평점이 3.7/4.5 이상인 학생 (4.3 만점 기준 3.54 이상)", true);
		jdbc.update("update scholarship_conditions set gpa_scale = 4.50 where scholarship_id = ?", cumulative);
		long ambiguous = addScholarship("gpa-ratio-unknown-period", "READY");
		addCondition(ambiguous, 1, "previousSemesterGpa", "GTE", "3.7", "성적평점 3.7/4.5 이상", true);
		long previous = addScholarship("gpa-ratio-explicit-period", "READY");
		addCondition(previous, 1, "previousSemesterGpa", "GTE", "3.7", "직전 학기 성적평점 3.7/4.5 이상", true);

		long below = startAnalysis();
		var profile = profiles.save(userId, json.readValue(PROFILE
				.replace("\"cumulativeGpa\":3.30", "\"cumulativeGpa\":3.7")
				.replace("\"previousSemesterGpa\":null", "\"previousSemesterGpa\":3.7"),
				StudentProfileSaveRequest.class)).profile();
		long boundary = Long.parseLong(analyses.create(userId, profile.version()).analysisId());

		assertThat(worker.runNext()).isTrue();
		assertThat(worker.runNext()).isTrue();
		assertThat(queryResult(below, cumulative, "eligibility_status")).isEqualTo("INELIGIBLE");
		assertThat(queryResult(boundary, cumulative, "eligibility_status")).isEqualTo("ELIGIBLE");
		assertThat(queryResult(boundary, previous, "eligibility_status")).isEqualTo("ELIGIBLE");
		assertThat(queryResult(boundary, ambiguous, "eligibility_status")).isEqualTo("NEEDS_REVIEW");
	}

	@Test
	void comparesPreviousGpaWithCommaSeparatedScalesOnlyWhenScopeAndValueMatch() {
		String paired = "직전 학기 평점 3.2/4.5, 3.0/4.3이상";
		long supported = addScholarship("gpa-paired-scales", "READY");
		addCondition(supported, 1, "previousSemesterGpa", "GTE", "3.2", paired, true);
		jdbc.update("update scholarship_conditions set gpa_scale = 4.50 where scholarship_id = ?", supported);
		long unexpectedSuffix = addScholarship("gpa-paired-unexpected-suffix", "READY");
		addCondition(unexpectedSuffix, 1, "previousSemesterGpa", "GTE", "3.2", paired + "   X", true);
		long onlyOtherScale = addScholarship("gpa-paired-ai-other-scale", "READY");
		addCondition(onlyOtherScale, 1, "previousSemesterGpa", "GTE", "3.0", paired, true);
		jdbc.update("update scholarship_conditions set gpa_scale = 4.30 where scholarship_id = ?", onlyOtherScale);
		long ambiguousPeriod = addScholarship("gpa-paired-unknown-period", "READY");
		addCondition(ambiguousPeriod, 1, "previousSemesterGpa", "GTE", "3.2",
				"평점 3.2/4.5, 3.0/4.3이상", true);
		long conflictingDirection = addScholarship("gpa-paired-conflicting", "READY");
		addCondition(conflictingDirection, 1, "previousSemesterGpa", "GTE", "3.2",
				"직전 학기 평점 3.2/4.5 이하, 3.0/4.3 이상", true);
		long unknownScale = addScholarship("gpa-unscoped-attachment", "READY");
		addCondition(unknownScale, 1, "previousSemesterGpa", "GTE", "3.0", "직전학기 성적 3.0 이상", true);
		addCondition(unknownScale, 1, "previousSemesterGpa", "GTE", "3.5", "직전학기 성적 3.5 이상", true);

		long missing = startAnalysis();
		long below = startAnalysisWithPreviousGpa("3.19");
		long boundary = startAnalysisWithPreviousGpa("3.20");
		assertThat(worker.runNext()).isTrue();
		assertThat(worker.runNext()).isTrue();
		assertThat(worker.runNext()).isTrue();

		assertThat(queryResult(missing, supported, "unresolved_conditions")).contains("PROFILE_VALUE_MISSING");
		assertThat(queryResult(below, supported, "eligibility_status")).isEqualTo("INELIGIBLE");
		assertThat(queryResult(boundary, supported, "eligibility_status")).isEqualTo("ELIGIBLE");
		for (long ambiguous : List.of(unexpectedSuffix, onlyOtherScale, ambiguousPeriod, conflictingDirection, unknownScale)) {
			assertThat(queryResult(boundary, ambiguous, "eligibility_status")).isEqualTo("NEEDS_REVIEW");
			assertThat(queryResult(boundary, ambiguous, "unresolved_conditions")).contains("UNSUPPORTED_RULE");
		}
	}

	@Test
	void keepsGradeReviewWhenApplicantTracksCannotBeResolved() {
		long scholarship = addScholarship("grade-unresolved-applicant-tracks", "READY");
		addCondition(scholarship, 1, "grade", "TEXT", null,
				"일반대 재학생 3학년 이상(전문대 및 농업계 대학 농식품계열 학과는 1학년 2학기 이상)", true);

		long id = startAnalysis();
		assertThat(worker.runNext()).isTrue();

		assertThat(queryResult(id, scholarship, "eligibility_status")).isEqualTo("NEEDS_REVIEW");
		assertThat(queryResult(id, scholarship, "unresolved_conditions")).contains("UNSUPPORTED_RULE");
	}

	@Test
	void comparesTheExactProductionGpaWordingAndReportsTheGap() {
		long scholarship = addScholarship("production-gpa-wording", "READY");
		addCondition(scholarship, 1, "previousSemesterGpa", "GTE", "2.5",
				"직전학기 성적 2.5점 이상 인 자(4.5점 만점 기준)", true);
		jdbc.update("update scholarship_conditions set gpa_scale = 4.50 where scholarship_id = ?", scholarship);

		long meets = startAnalysisWithPreviousGpa("4.0");
		long missed = startAnalysisWithPreviousGpa("2.0");
		assertThat(worker.runNext()).isTrue();
		assertThat(worker.runNext()).isTrue();
		assertThat(queryResult(meets, scholarship, "eligibility_status")).isEqualTo("ELIGIBLE");
		assertThat(queryResult(missed, scholarship, "eligibility_status")).isEqualTo("INELIGIBLE");
		var unmet = json.readTree(queryResult(missed, scholarship, "unmet_conditions")).get(0);
		assertThat(unmet.path("gap").decimalValue()).isEqualByComparingTo("0.5");
	}

	@Test
	void requiresReviewWhenExplicitGpaQuoteOmitsAnAlternativeFromTheBody() {
		String quote = "직전학기 성적 2.5점 이상 인 자(4.5점 만점 기준)";
		long scholarship = addGpaNotice("gpa-explicit-clipped-alternative", "가천대학교",
				quote + " 또는 지도교수 추천자", quote, "previousSemesterGpa", "2.5");
		jdbc.update("update scholarship_conditions set gpa_scale = 4.50 where scholarship_id = ?", scholarship);

		long id = startAnalysisWithPreviousGpa("2.0");
		assertThat(worker.runNext()).isTrue();
		assertThat(queryResult(id, scholarship, "eligibility_status")).isEqualTo("NEEDS_REVIEW");
		assertThat(queryResult(id, scholarship, "unresolved_conditions")).contains("UNSUPPORTED_RULE");
	}

	@Test
	void defaultsOnlyVerifiedGachonGpaWithNoOtherGradingBasis() {
		String cumulative = "전체 평점 3.0 이상";
		String previous = "가천대학교 직전학기 성적 2.5 이상인 학생";
		long schoolIssuer = addGpaNotice("gpa-school-issuer", "가천대학교", cumulative, cumulative, "cumulativeGpa", "3.0");
		long namedSchool = addGpaNotice("gpa-named-school", "외부 재단", previous, previous, "previousSemesterGpa", "2.5");
		long external = addGpaNotice("gpa-external", "외부 재단", cumulative, cumulative, "cumulativeGpa", "3.0");
		long unverified = addGpaNotice("gpa-unverified", "가천대학교", "학교 안내", cumulative, "cumulativeGpa", "3.0");
		long otherScale = addGpaNotice("gpa-other-scale", "가천대학교", "4.3점 만점 기준. " + cumulative,
				cumulative, "cumulativeGpa", "3.0");
		long differentValue = addGpaNotice("gpa-wrong-value", "가천대학교", cumulative, cumulative, "cumulativeGpa", "3.5");
		long clipped = addGpaNotice("gpa-clipped-alternative", "가천대학교", cumulative + "인 자 또는 지도교수 추천자",
				cumulative, "cumulativeGpa", "3.0");

		long id = startAnalysisWithPreviousGpa("4.0");
		assertThat(worker.runNext()).isTrue();
		for (long scholarship : List.of(schoolIssuer, namedSchool)) {
			assertThat(queryResult(id, scholarship, "eligibility_status")).isEqualTo("ELIGIBLE");
		}
		for (long scholarship : List.of(external, unverified, otherScale, differentValue, clipped)) {
			assertThat(queryResult(id, scholarship, "eligibility_status")).isEqualTo("NEEDS_REVIEW");
			assertThat(queryResult(id, scholarship, "unresolved_conditions")).contains("UNSUPPORTED_RULE");
		}
	}

	@Test
	void defaultsCumulativeGpaOnGachonBoardWithoutRequiringTheSchoolName() {
		String quoted = "본교 전체 평균평점이 3.8이상인 자";
		long original = addGpaNotice("gpa-board-production-wording", "효림장학재단",
				quoted, quoted, "cumulativeGpa", "3.8");
		String plain = "전체 평균 평점 3.8 이상";
		long withoutSchoolName = addGpaNotice("gpa-board-no-school-name", "외부 재단",
				"한국대학교에서 장학 설명회를 개최한다. " + plain, plain, "cumulativeGpa", "3.8");
		jdbc.update("update scholarship_versions set source_url = ? where scholarship_id in (?, ?)",
				"https://www.gachon.ac.kr/bbs/kor/478/125845/artclView.do", original, withoutSchoolName);

		for (String gpa : List.of("3.7", "3.8", "3.9")) {
			var profile = profiles.save(userId, json.readValue(PROFILE.replace("\"cumulativeGpa\":3.30",
					"\"cumulativeGpa\":" + gpa), StudentProfileSaveRequest.class)).profile();
			long id = Long.parseLong(analyses.create(userId, profile.version()).analysisId());
			assertThat(worker.runNext()).isTrue();
			String status = "3.7".equals(gpa) ? "INELIGIBLE" : "ELIGIBLE";
			for (long scholarship : List.of(original, withoutSchoolName)) {
				assertThat(queryResult(id, scholarship, "eligibility_status")).as("GPA %s", gpa).isEqualTo(status);
			}
		}
	}

	@Test
	void keepsAmbiguousGpaOnGachonBoardForReview() {
		String quote = "본교 전체 평균평점이 3.8이상인 자";
		long alternativeScale = addGpaNotice("gpa-board-other-scale", "외부 재단",
				"4.3 만점 기준. " + quote, quote, "cumulativeGpa", "3.8");
		long percentile = addGpaNotice("gpa-board-percentile", "외부 재단",
				quote + ". 백분위 환산 점수로 심사", quote, "cumulativeGpa", "3.8");
		long otherSchool = addGpaNotice("gpa-board-other-school", "외부 재단",
				"전적 대학 전체 평균평점으로 평가한다. " + quote, quote, "cumulativeGpa", "3.8");
		long otherNamedSchool = addGpaNotice("gpa-board-other-school-name", "외부 재단",
				"한국대학교 " + quote, quote, "cumulativeGpa", "3.8");
		long exception = addGpaNotice("gpa-board-exception", "외부 재단",
				quote + ". 다만 추천자에게는 예외 적용", quote, "cumulativeGpa", "3.8");
		long annotatedException = addGpaNotice("gpa-board-annotated-exception", "외부 재단",
				quote + ". ※ 다만 추천자에게는 예외 적용", quote, "cumulativeGpa", "3.8");
		String clippedQuote = "전체 평균평점이 3.8이상인 자";
		long acquiredElsewhere = addGpaNotice("gpa-board-earned-at-other-school", "외부 재단",
				"한국대학교에서 취득한 " + clippedQuote, clippedQuote, "cumulativeGpa", "3.8");
		long unverified = addGpaNotice("gpa-board-unverified", "외부 재단",
				"학교 안내", quote, "cumulativeGpa", "3.8");
		long wrongPeriod = addGpaNotice("gpa-board-wrong-term", "외부 재단",
				quote, quote, "previousSemesterGpa", "3.8");
		long unrelatedBoard = addGpaNotice("gpa-wrong-board", "외부 재단",
				quote, quote, "cumulativeGpa", "3.8");
		long unrelatedHost = addGpaNotice("gpa-wrong-host", "외부 재단",
				quote, quote, "cumulativeGpa", "3.8");
		for (long scholarship : List.of(alternativeScale, percentile, otherSchool, acquiredElsewhere, exception,
				annotatedException, unverified, wrongPeriod)) {
			jdbc.update("update scholarship_versions set source_url = ? where scholarship_id = ?",
					"https://www.gachon.ac.kr/bbs/kor/478/125845/artclView.do", scholarship);
		}
		jdbc.update("update scholarship_versions set source_url = ? where scholarship_id = ?",
				"https://www.gachon.ac.kr/bbs/kor/479/125845/artclView.do", unrelatedBoard);
		jdbc.update("update scholarship_versions set source_url = ? where scholarship_id = ?",
				"https://www.gachon.ac.kr.example.test/bbs/kor/478/125845/artclView.do", unrelatedHost);
		jdbc.update("update scholarship_versions set source_url = ?, source_text = ? where scholarship_id = ?",
				"https://www.gachon.ac.kr/bbs/kor/478/125845/artclView.do",
				"한국대학교 전체 평균평점이 3.8이상인 자. " + quote, otherNamedSchool);

		long id = startAnalysisWithPreviousGpa("4.0");
		assertThat(worker.runNext()).isTrue();
		for (long scholarship : List.of(alternativeScale, percentile, otherSchool, otherNamedSchool, acquiredElsewhere,
				exception, annotatedException, unverified, wrongPeriod, unrelatedBoard, unrelatedHost)) {
			assertThat(queryResult(id, scholarship, "eligibility_status")).as("scholarship %s", scholarship)
					.isEqualTo("NEEDS_REVIEW");
			assertThat(queryResult(id, scholarship, "unresolved_conditions")).contains("UNSUPPORTED_RULE");
		}
	}

	private long startAnalysisWithPreviousGpa(String gpa) {
		var profile = profiles.save(userId, json.readValue(PROFILE.replace("\"previousSemesterGpa\":null",
				"\"previousSemesterGpa\":" + gpa), StudentProfileSaveRequest.class)).profile();
		return Long.parseLong(analyses.create(userId, profile.version()).analysisId());
	}

	private long addGpaNotice(String key, String issuer, String body, String quote, String field, String threshold) {
		long scholarship = addScholarship(key, "READY");
		jdbc.update("update scholarship_versions set organization = ?, source_text = ? where scholarship_id = ?",
				issuer, body, scholarship);
		addCondition(scholarship, 1, field, "GTE", threshold, quote, true);
		return scholarship;
	}

	@Test
	void comparesTheRegisteredAddressAtAnalysisSubmission() {
		long province = addScholarship("residence-province", "READY");
		addCondition(province, 1, "residenceAddress", "EQ", "\"경기도\"", "경기도에 1년 이상 주민등록", true);
		long district = addScholarship("residence-district", "READY");
		addCondition(district, 1, "residenceAddress", "EQ", "\"서울특별시 중구\"", "서울특별시 중구에 1년 이상 주민등록", true);
		String fixture = PROFILE.replace("\"residence\":null", """
				"residence":{"status":"REGISTERED","sidoCode":"41","sigunguCode":"41135"}
				""");
		var profile = profiles.save(userId, json.readValue(fixture, StudentProfileSaveRequest.class)).profile();
		long id = Long.parseLong(analyses.create(userId, profile.version()).analysisId());
		profiles.save(userId, json.readValue(PROFILE, StudentProfileSaveRequest.class));

		assertThat(worker.runNext()).isTrue();
		assertThat(queryResult(id, province, "eligibility_status")).isEqualTo("ELIGIBLE");
		assertThat(queryResult(id, district, "eligibility_status")).isEqualTo("INELIGIBLE");
		var unmet = json.readTree(queryResult(id, district, "unmet_conditions")).get(0);
		assertThat(unmet.path("actualValue").asString()).isEqualTo("경기도 성남시 분당구");
	}

	@Test
	void comparesPinnedIncomeAndWelfareEligibility() {
		long income = addScholarship("income-match", "READY");
		addCondition(income, 1, "incomeBracket", "LTE", "4", "2026년 2학기 4구간 이하", true);
		long welfare = addScholarship("welfare-required", "READY");
		addCondition(welfare, 1, "other", "TEXT", null, "기초생활수급자", true);
		String fixture = PROFILE.replace("\"incomeAssessment\":null", """
				"incomeAssessment":{"status":"CALCULATED","year":2026,"semester":2,"scale":"TEN_BRACKETS","bracket":"4"}
				""").replace("\"specialEligibility\":null", "\"specialEligibility\":\"NONE\"");
		var profile = profiles.save(userId, json.readValue(fixture, StudentProfileSaveRequest.class)).profile();
		long id = Long.parseLong(analyses.create(userId, profile.version()).analysisId());
		profiles.save(userId, json.readValue(PROFILE, StudentProfileSaveRequest.class));

		assertThat(worker.runNext()).isTrue();
		assertThat(queryResult(id, income, "eligibility_status")).isEqualTo("ELIGIBLE");
		assertThat(queryResult(id, welfare, "eligibility_status")).isEqualTo("INELIGIBLE");
	}

	@Test
	void comparesPinnedDepartmentCodesAgainstConfiguredAnnouncementNames() {
		long matched = addScholarship("department-matched", "READY");
		addCondition(matched, 1, "department", "EQ", "\"IT융합대학 컴퓨터공학과\"", "IT융합대학 컴퓨터공학과 재학생", true);
		long ambiguous = addScholarship("department-ambiguous", "READY");
		addCondition(ambiguous, 1, "department", "EQ", "\"CS\"", "컴퓨터공학과 재학생", true);
		long dotted = addScholarship("department-with-middle-dot", "READY");
		addCondition(dotted, 1, "department", "EQ", "\"GAME_VIDEO\"", "게임·영상학과 재학생", true);
		long unmapped = addScholarship("department-unmapped", "READY");
		addCondition(unmapped, 1, "department", "IN", "[\"CS\",\"미등록학과\"]", "지원 대상 학과", true);

		long analysis = startAnalysis();
		profiles.save(userId, json.readValue(PROFILE.replace("\"departmentCode\":\"CS\"", "\"departmentCode\":null"),
				StudentProfileSaveRequest.class));

		assertThat(worker.runNext()).isTrue();
		assertThat(queryResult(analysis, matched, "eligibility_status")).isEqualTo("ELIGIBLE");
		assertThat(queryResult(analysis, unmapped, "eligibility_status")).isEqualTo("NEEDS_REVIEW");
		assertThat(queryResult(analysis, ambiguous, "eligibility_status")).isEqualTo("NEEDS_REVIEW");
		assertThat(queryResult(analysis, dotted, "eligibility_status")).isEqualTo("INELIGIBLE");
	}

	@Test
	void comparesTheDepartmentListWithTheChemistryTypoFromTheAnnouncement() {
		var departments = List.of("화공생명공학전공", "바이오나노학과", "식품생명공학과", "생명과학과",
				"화학화", "약학과", "바이오로직스학과");
		String quote = String.join(", ", departments);
		long scholarship = addDepartmentNotice("department-chemistry-typo",
				"2026-2학기 재학생으로서 아래 소속전공분야에 해당하는 자. " + quote,
				quote, "IN", json.writeValueAsString(departments), true);

		long outside = startAnalysis();
		var chemistry = profiles.save(userId, json.readValue(PROFILE.replace("\"CS\"", "\"CHEMISTRY\""),
				StudentProfileSaveRequest.class)).profile();
		long inside = Long.parseLong(analyses.create(userId, chemistry.version()).analysisId());

		assertThat(worker.runNext()).isTrue();
		assertThat(worker.runNext()).isTrue();
		assertThat(queryResult(outside, scholarship, "eligibility_status")).isEqualTo("INELIGIBLE");
		assertThat(queryResult(outside, scholarship, "unmet_conditions")).contains("CONDITION_NOT_MET");
		assertThat(queryResult(inside, scholarship, "eligibility_status")).isEqualTo("ELIGIBLE");
	}

	@Test
	void comparesOnlyTheParentDepartmentOfVerifiedNoticeWideRestrictions() {
		String quote = "공고 전체 필수 지원 자격: 기악과(관현악전공)만 선발.";
		long notice = addDepartmentNotice("department-specialization", "지원 안내. " + quote, quote, "TEXT", null, true);
		long headed = addDepartmentNotice("department-specialization-heading",
				"<p>지원 안내:</p><p>" + quote + "</p><p>마감일을 확인해 주세요.</p>", quote, "TEXT", null, true);
		long blockHeading = addDepartmentNotice("department-specialization-block",
				"<h3>지원 안내</h3><p>" + quote + "</p>", "지원 안내 " + quote, "TEXT", null, true);
		long structured = addDepartmentNotice("department-specialization-structured", quote, quote,
				"EQ", "\"INSTRUMENTAL_MUSIC\"", true);

		long otherDepartment = startAnalysis();
		var instrumentalMusic = profiles.save(userId, json.readValue(PROFILE.replace("\"CS\"", "\"INSTRUMENTAL_MUSIC\""),
				StudentProfileSaveRequest.class)).profile();
		long sameDepartment = Long.parseLong(analyses.create(userId, instrumentalMusic.version()).analysisId());
		var noDepartment = profiles.save(userId, json.readValue(PROFILE.replace("\"CS\"", "null"),
				StudentProfileSaveRequest.class)).profile();
		long missingDepartment = Long.parseLong(analyses.create(userId, noDepartment.version()).analysisId());

		for (int job = 0; job < 3; job++) {
			assertThat(worker.runNext()).isTrue();
		}
		for (long scholarship : List.of(notice, headed, blockHeading, structured)) {
			assertThat(queryResult(otherDepartment, scholarship, "eligibility_status")).isEqualTo("INELIGIBLE");
			assertThat(queryResult(otherDepartment, scholarship, "unmet_conditions")).contains("CONDITION_NOT_MET");
			assertThat(queryResult(sameDepartment, scholarship, "eligibility_status")).isEqualTo("NEEDS_REVIEW");
			assertThat(queryResult(missingDepartment, scholarship, "eligibility_status")).isEqualTo("NEEDS_REVIEW");
			assertThat(queryResult(missingDepartment, scholarship, "unresolved_conditions"))
					.contains("PROFILE_VALUE_MISSING");
		}
	}

	@Test
	void leavesLocalOptionalOrUnverifiableDepartmentRestrictionsForReview() {
		String local = "기악과(관현악전공)만 선발";
		String scoped = "모든 근로지 공통 지원 자격: " + local;
		long unknownScope = addDepartmentNotice("department-unknown-scope", local, local, "EQ", "\"기악과\"", true);
		long worksite = addDepartmentNotice("department-worksite-scope", "음악학과 행정실: " + local,
				"음악학과 행정실: " + local, "TEXT", null, true);
		long priority = addDepartmentNotice("department-priority", "체육전공 우선 선발", "체육전공 우선 선발",
				"EQ", "\"PHYSICAL_EDUCATION\"", false);
		long clipped = addDepartmentNotice("department-clipped", scoped + " 또는 지도교수 추천자",
				scoped, "TEXT", null, true);
		long exception = addDepartmentNotice("department-exception", scoped + ". 다만 추천자는 지원 가능.",
				scoped + ".", "TEXT", null, true);
		long annotatedException = addDepartmentNotice("department-annotated-exception",
				scoped + ". ※ 다만 추천자는 지원 가능.", scoped + ".", "TEXT", null, true);
		long implicitException = addDepartmentNotice("department-implicit-exception",
				scoped + ". 추천자는 학과와 관계없이 지원 가능.", scoped + ".", "TEXT", null, true);
		long embeddedHeading = addDepartmentNotice("department-embedded-heading",
				"음악학과 행정실의 지원 안내: " + scoped + ".", scoped + ".", "TEXT", null, true);
		long conflicting = addDepartmentNotice("department-contradictory-code", scoped, scoped,
				"EQ", "\"VOCAL_MUSIC\"", true);
		long unverified = addDepartmentNotice("department-unverified", "일반 안내", scoped, "TEXT", null, true);
		long attachment = addDepartmentNotice("department-attachment", scoped, scoped, "TEXT", null, true);
		long document = addDocument(attachment, 1, "근로지 상세.pdf", OriginalFileType.PDF, "a");
		jdbc.update("update scholarship_conditions set source_document_id = ? where scholarship_id = ?", document, attachment);

		long analysis = startAnalysis();
		assertThat(worker.runNext()).isTrue();
		for (long scholarship : List.of(unknownScope, worksite, clipped, exception, annotatedException, implicitException,
				embeddedHeading, conflicting, unverified, attachment)) {
			assertThat(queryResult(analysis, scholarship, "eligibility_status")).isEqualTo("NEEDS_REVIEW");
			assertThat(queryResult(analysis, scholarship, "unresolved_conditions")).contains("UNSUPPORTED_RULE");
		}
		assertThat(queryResult(analysis, priority, "eligibility_status")).isEqualTo("ELIGIBLE");
		assertThat(json.readTree(queryResult(analysis, priority, "unmet_conditions")).isEmpty()).isTrue();
	}

	private long addDepartmentNotice(String key, String body, String quote, String operator, String expected, boolean required) {
		long scholarship = addScholarship(key, "READY");
		setSourceText(scholarship, body);
		addCondition(scholarship, 1, "department", operator, expected, quote, required);
		return scholarship;
	}

	@Test
	void comparesOnlyVerifiableCumulativeVolunteerMinimumsAndPreservesExactGaps() {
		var profile = profiles.save(userId, json.readValue(PROFILE.replace("\"volunteerMinutes\":750", "\"volunteerMinutes\":1800"),
				StudentProfileSaveRequest.class)).profile();
		long unmet = addVolunteerCondition("volunteer-unmet", "40", "누적 봉사시간 40시간 이상");
		long exact = addVolunteerCondition("volunteer-exact", "30", "봉사활동 누적 30시간 이상");
		long above = addVolunteerCondition("volunteer-above", "29.5", "총 봉사시간 29.5시간 이상.");
		long period = addVolunteerCondition("volunteer-period", "40", "최근 1년간 누적 봉사시간 40시간 이상");
		long semester = addVolunteerCondition("volunteer-semester", "40", "직전 학기 누적 봉사시간 40시간 이상");
		long ambiguous = addVolunteerCondition("volunteer-ambiguous", "40", "봉사시간 40시간 이상");
		long wrongDayUnit = addVolunteerCondition("volunteer-wrong-unit", "40", "누적 봉사시간 40분 이상");
		long wrongNumber = addVolunteerCondition("volunteer-wrong-threshold", "40", "누적 봉사시간 30시간 이상");
		long compound = addVolunteerCondition("volunteer-compound", "40", "누적 봉사시간 40시간 이상 또는 학교장 추천");
		long fineGrained = addVolunteerCondition("volunteer-fine-grained", "30.02", "누적 봉사시간 30.02시간 이상");
		long id = Long.parseLong(analyses.create(userId, profile.version()).analysisId());
		assertThat(worker.runNext()).isTrue();

		assertThat(queryResult(id, exact, "eligibility_status")).isEqualTo("ELIGIBLE");
		assertThat(queryResult(id, above, "eligibility_status")).isEqualTo("ELIGIBLE");
		assertThat(queryResult(id, unmet, "eligibility_status")).isEqualTo("INELIGIBLE");
		var shortfall = json.readTree(queryResult(id, unmet, "unmet_conditions")).get(0);
		assertThat(shortfall.path("field").asString()).isEqualTo("volunteerHours");
		assertThat(shortfall.path("actualValue").decimalValue()).isEqualByComparingTo("30");
		assertThat(shortfall.path("gap").decimalValue()).isEqualByComparingTo("10");
		assertThat(shortfall.path("unit").asString()).isEqualTo("시간");
		assertThat(shortfall.path("message").asString()).isEqualTo("봉사시간이 10시간 부족합니다.");
		var fineGap = json.readTree(queryResult(id, fineGrained, "unmet_conditions")).get(0);
		assertThat(fineGap.path("gap").decimalValue()).isEqualByComparingTo("0.02");
		for (long target : List.of(period, semester, ambiguous, wrongDayUnit, wrongNumber, compound)) {
			assertThat(queryResult(id, target, "eligibility_status")).isEqualTo("NEEDS_REVIEW");
			var review = json.readTree(queryResult(id, target, "unresolved_conditions")).get(0);
			assertThat(review.path("reasonCode").asString()).isEqualTo("UNSUPPORTED_RULE");
			assertThat(review.path("gap").isNull()).isTrue();
		}

		var minuteProfile = profiles.save(userId, json.readValue(PROFILE.replace("\"volunteerMinutes\":750", "\"volunteerMinutes\":1799"),
				StudentProfileSaveRequest.class)).profile();
		long minuteAnalysis = Long.parseLong(analyses.create(userId, minuteProfile.version()).analysisId());
		assertThat(worker.runNext()).isTrue();
		var minuteGap = json.readTree(queryResult(minuteAnalysis, exact, "unmet_conditions")).get(0);
		assertThat(minuteGap.path("actualValue").decimalValue()).isEqualByComparingTo("1799");
		assertThat(minuteGap.path("gap").decimalValue()).isEqualByComparingTo("1");
		assertThat(minuteGap.path("unit").asString()).isEqualTo("분");

		var missingProfile = profiles.save(userId, json.readValue(PROFILE.replace("\"volunteerMinutes\":750", "\"volunteerMinutes\":null"),
				StudentProfileSaveRequest.class)).profile();
		long missingAnalysis = Long.parseLong(analyses.create(userId, missingProfile.version()).analysisId());
		assertThat(worker.runNext()).isTrue();
		assertThat(queryResult(missingAnalysis, exact, "eligibility_status")).isEqualTo("NEEDS_REVIEW");
		var missing = json.readTree(queryResult(missingAnalysis, exact, "unresolved_conditions")).get(0);
		assertThat(missing.path("reasonCode").asString()).isEqualTo("PROFILE_VALUE_MISSING");
		assertThat(missing.path("actualValue").isNull()).isTrue();
	}

	private long addVolunteerCondition(String key, String threshold, String quote) {
		long scholarship = addScholarship(key, "READY");
		addCondition(scholarship, 1, "volunteerHours", "GTE", threshold, quote, true);
		return scholarship;
	}

	@Test
	void comparesCompletedYearsAndCalendarYearAgeOnlyFromAnExplicitReference() {
		long before = addAgeCondition("age-before", "GTE", "22", "2026년 5월 31일 기준 만 22세 이상");
		long birthday = addAgeCondition("age-birthday", "GTE", "22", "만 나이 22세 이상 (2026-06-01 기준)");
		long after = addAgeCondition("age-after", "GTE", "22", "2026. 6. 2. 기준 만 22세 이상");
		long calendarYear = addAgeCondition("age-year", "GTE", "22", "2026년 기준 연 나이 22세 이상");
		long calendarDate = addAgeCondition("age-year-with-date", "LTE", "22", "연나이 22세 이하 (2026-05-31 기준)");
		long maxMissed = addAgeCondition("age-max-missed", "LTE", "21", "2026-06-02 기준 만 21세 이하");
		long maxExact = addAgeCondition("age-max-exact", "LTE", "22", "2026-06-02 기준 만 22세 이하");
		long noDate = addAgeCondition("age-no-date", "GTE", "22", "만 22세 이상");
		long onlyYear = addAgeCondition("age-no-month-day", "GTE", "22", "2026년 기준 만 22세 이상");
		long unspecified = addAgeCondition("age-no-method", "GTE", "22", "2026-06-02 기준 22세 이상");
		long invalidDate = addAgeCondition("age-invalid-date", "GTE", "22", "2026년 2월 30일 기준 만 22세 이상");
		long wrongThreshold = addAgeCondition("age-threshold-mismatch", "GTE", "22", "2026-06-02 기준 만 21세 이상");
		long wrongOperator = addAgeCondition("age-operator-mismatch", "GTE", "22", "2026-06-02 기준 만 22세 이하");
		long incompleteRange = addAgeCondition("age-compound", "GTE", "22", "2026-06-02 기준 만 22세 이상 25세 이하");
		long beforeBirth = addAgeCondition("age-reference-before-birth", "GTE", "22", "2003-01-01 기준 만 22세 이상");
		long beforeBirthInSameYear = addAgeCondition("age-reference-before-birth-same-year", "LTE", "22",
				"2004-05-31 기준 연 나이 22세 이하");
		long id = startAnalysis();
		assertThat(worker.runNext()).isTrue();

		for (long eligible : List.of(birthday, after, calendarYear, calendarDate, maxExact)) {
			assertThat(queryResult(id, eligible, "eligibility_status")).isEqualTo("ELIGIBLE");
		}
		assertThat(queryResult(id, before, "eligibility_status")).isEqualTo("INELIGIBLE");
		var notYet = json.readTree(queryResult(id, before, "unmet_conditions")).get(0);
		assertThat(notYet.path("actualValue").asInt()).isEqualTo(21);
		assertThat(notYet.path("gap").decimalValue()).isEqualByComparingTo("1");
		assertThat(notYet.path("unit").asString()).isEqualTo("세");
		assertThat(queryResult(id, maxMissed, "eligibility_status")).isEqualTo("INELIGIBLE");
		var exceeded = json.readTree(queryResult(id, maxMissed, "unmet_conditions")).get(0);
		assertThat(exceeded.path("actualValue").asInt()).isEqualTo(22);
		assertThat(exceeded.path("gap").decimalValue()).isEqualByComparingTo("1");
		for (long review : List.of(noDate, onlyYear, unspecified, invalidDate, wrongThreshold, wrongOperator, incompleteRange)) {
			assertThat(queryResult(id, review, "eligibility_status")).isEqualTo("NEEDS_REVIEW");
			assertThat(json.readTree(queryResult(id, review, "unresolved_conditions")).get(0).path("reasonCode").asString())
					.isEqualTo("UNSUPPORTED_RULE");
		}

		for (long review : List.of(beforeBirth, beforeBirthInSameYear)) {
			assertThat(queryResult(id, review, "eligibility_status")).isEqualTo("NEEDS_REVIEW");
			var inconsistent = json.readTree(queryResult(id, review, "unresolved_conditions")).get(0);
			assertThat(inconsistent.path("reasonCode").asString()).isEqualTo("UNSUPPORTED_RULE");
			assertThat(inconsistent.path("message").asString()).contains("나이 기준 시점이 출생일보다 이전");
			assertThat(inconsistent.path("actualValue").isNull()).isTrue();
		}

		var profile = profiles.save(userId, json.readValue(PROFILE.replace("\"2004-06-01\"", "null"),
				StudentProfileSaveRequest.class)).profile();
		long missing = Long.parseLong(analyses.create(userId, profile.version()).analysisId());
		assertThat(worker.runNext()).isTrue();
		assertThat(queryResult(missing, birthday, "eligibility_status")).isEqualTo("NEEDS_REVIEW");
		var unresolved = json.readTree(queryResult(missing, birthday, "unresolved_conditions")).get(0);
		assertThat(unresolved.path("reasonCode").asString()).isEqualTo("PROFILE_VALUE_MISSING");
		assertThat(unresolved.path("actualValue").isNull()).isTrue();
	}

	@Test
	void leavesAgeUnresolvedWhenItsQuoteIsOutsideThePinnedBodyOrCitesAnAttachment() {
		String quote = "2026년 기준 연 나이 22세 이상";
		long missingQuote = addScholarship("age-unverified-quote", "READY");
		setSourceText(missingQuote, "<p>학생 대상 안내</p>");
		addCondition(missingQuote, 1, "age", "GTE", "22", quote, true);
		long unverifiedAttachment = addAgeCondition("age-unverified-attachment", "GTE", "22", quote);
		long document = addDocument(unverifiedAttachment, 1, "자격조건.pdf", OriginalFileType.PDF, "a");
		jdbc.update("update scholarship_conditions set source_document_id = ? where scholarship_id = ?", document,
				unverifiedAttachment);

		long id = startAnalysis();
		addVersion(missingQuote, 2);
		jdbc.update("update scholarship_versions set source_text = ? where scholarship_id = ? and version = 2", quote,
				missingQuote);
		assertThat(worker.runNext()).isTrue();

		for (long target : List.of(missingQuote, unverifiedAttachment)) {
			assertThat(queryResult(id, target, "eligibility_status")).isEqualTo("NEEDS_REVIEW");
			var unresolved = json.readTree(queryResult(id, target, "unresolved_conditions")).get(0);
			assertThat(unresolved.path("reasonCode").asString()).isEqualTo("UNSUPPORTED_RULE");
			assertThat(unresolved.path("actualValue").isNull()).isTrue();
		}
		assertThat(queryResult(id, missingQuote, "evidence_status")).isEqualTo("UNAVAILABLE");
		assertThat(queryResult(id, unverifiedAttachment, "evidence_status")).isEqualTo("PARTIAL");
	}

	private long addAgeCondition(String key, String operator, String threshold, String quote) {
		long scholarship = addScholarship(key, "READY");
		setSourceText(scholarship, "<p>" + quote + "</p>");
		addCondition(scholarship, 1, "age", operator, threshold, quote, true);
		return scholarship;
	}

	private record GpaCase(String key, String operator, String threshold, String quote, String expectedStatus) { }

	@Test
	void marksAbandonedClaimsFailedAndLeavesRecentClaimsRunning() {
		long abandoned = startAnalysis();
		long current = startAnalysis();
		assertThat(execution.claimNext()).contains(abandoned);
		assertThat(execution.claimNext()).contains(current);
		Instant created = clock.instant().minusSeconds(600).truncatedTo(ChronoUnit.MICROS);
		jdbc.update("update analyses set created_at = ?, started_at = ? where analysis_id = ?",
				utc(created), utc(created), abandoned);
		execution.failAbandoned();
		assertThat(analyses.findStatus(userId, Long.toString(abandoned)).status()).isEqualTo(AnalysisStatus.FAILED);
		assertThat(analyses.findStatus(userId, Long.toString(current)).status()).isEqualTo(AnalysisStatus.RUNNING);
	}

	@Test
	void returnsPagedRecommendationsFromPinnedVersionsAndStoredResults() throws Exception {
		long eligible = addScholarship("recommend-eligible", "READY");
		addCondition(eligible, 1, "grade", "EQ", "3", "", true);
		var deadline = clock.instant().plusSeconds(7200).truncatedTo(ChronoUnit.SECONDS);
		jdbc.update("update scholarship_versions set title = ?, application_end_at = ? where scholarship_id = ?",
				"분석 시점 공고", utc(deadline), eligible);

		long excluded = addScholarship("recommend-excluded", "PENDING");
		long ineligible = addScholarship("recommend-ineligible", "READY");
		addCondition(ineligible, 1, "cumulativeGpa", "GTE", "3.50", "전체평점 3.50 이상(4.5 만점)", true);
		addCondition(ineligible, 1, "other", "TEXT", null, "학과장 추천 필요", true);
		long needsReview = addScholarship("recommend-needs-review", "READY");
		long analysisId = startAnalysis();
		addVersion(eligible, 2);
		assertThat(worker.runNext()).isTrue();

		var url = recommendationsUrl(analysisId);
		var bearer = authorization(userId, UserRole.USER);
		mockMvc.perform(get(url).header("Authorization", bearer))
				.andExpect(status().isOk())
				.andExpect(header().string("Cache-Control", "no-store"))
				.andExpect(jsonPath("$.meta.requestId").isString())
				.andExpect(jsonPath("$.data.analysisId").value(Long.toString(analysisId)))
				.andExpect(jsonPath("$.data.profileVersion").value(1))
				.andExpect(jsonPath("$.data.page").value(0))
				.andExpect(jsonPath("$.data.size").value(20))
				.andExpect(jsonPath("$.data.totalPages").value(1))
				.andExpect(jsonPath("$.data.totalElements").value(3))
				.andExpect(jsonPath("$.data.items[*].scholarshipId", contains(
						Long.toString(needsReview), Long.toString(ineligible), Long.toString(eligible))))
				.andExpect(jsonPath("$.data.items[*].eligibilityStatus", contains("NEEDS_REVIEW", "INELIGIBLE", "ELIGIBLE")))
				.andExpect(jsonPath("$.data.items[0].unresolvedConditions[0].conditionId").value(nullValue()))
				.andExpect(jsonPath("$.data.items[1].reasons[0]").isString())
				.andExpect(jsonPath("$.data.items[1].unmetConditions[0].actualValue").value(3.3))
				.andExpect(jsonPath("$.data.items[1].unmetConditions[0].gap").value(0.2))
				.andExpect(jsonPath("$.data.items[1].unresolvedConditions[0].reasonCode").value("UNSUPPORTED_RULE"))
				.andExpect(jsonPath("$.data.items[2].title").value("합성 공고"))
				.andExpect(jsonPath("$.data.items[2].scholarshipVersion").value(2))
				.andExpect(jsonPath("$.data.items[2].applicationEndAt").isString())
				.andExpect(jsonPath("$.data.items[2].applicationPeriodStatus").value("OPEN"))
				.andExpect(jsonPath("$.data.items[2].applicationPeriodMessage").value(nullValue()))
				.andExpect(jsonPath("$.data.items[2].unmetConditions").isEmpty());
		assertThat(queryResult(analysisId, excluded, "eligibility_status")).isNull();

		mockMvc.perform(get(url).header("Authorization", bearer).param("page", "1").param("size", "1"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items[*].scholarshipId", contains(Long.toString(ineligible))))
				.andExpect(jsonPath("$.data.totalPages").value(3));
		mockMvc.perform(get(url).header("Authorization", bearer).param("eligibilityStatus", "ELIGIBLE").param("size", "1"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items[*].scholarshipId", contains(Long.toString(eligible))))
				.andExpect(jsonPath("$.data.totalPages").value(1))
				.andExpect(jsonPath("$.data.totalElements").value(1));
		mockMvc.perform(get(url).header("Authorization", bearer).param("eligibilityStatus", "INELIGIBLE")
						.param("page", Integer.toString(Integer.MAX_VALUE)).param("size", "100"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items").isEmpty())
				.andExpect(jsonPath("$.data.totalPages").value(1))
				.andExpect(jsonPath("$.data.totalElements").value(1));
	}

	@Test
	void onlyAllowsValidRequestsForOwnedCompletedAnalyses() throws Exception {
		long analysisId = startAnalysis();
		var url = recommendationsUrl(analysisId);
		var bearer = authorization(userId, UserRole.USER);
		var other = users.save(User.create("other-" + UUID.randomUUID() + "@example.test", "test-hash",
				UserRole.USER, "테스트", clock.instant(), false));
		mockMvc.perform(get(url)).andExpect(status().isUnauthorized());
		mockMvc.perform(get(url).header("Authorization", authorization(userId, UserRole.ADMIN)))
				.andExpect(status().isForbidden());
		mockMvc.perform(get(url).header("Authorization", authorization(other.getId().toString(), UserRole.USER)))
				.andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
		mockMvc.perform(get(recommendationsUrl(Long.MAX_VALUE)).header("Authorization", bearer))
				.andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
		mockMvc.perform(get(url).header("Authorization", bearer).param("page", "-1"))
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
		mockMvc.perform(get(url).header("Authorization", bearer).param("size", "101"))
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
		mockMvc.perform(get(url).header("Authorization", bearer).param("eligibilityStatus", "UNKNOWN"))
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
		mockMvc.perform(get(url).header("Authorization", bearer))
				.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ANALYSIS_NOT_COMPLETED"));

		assertThat(execution.claimNext()).contains(analysisId);
		mockMvc.perform(get(url).header("Authorization", bearer))
				.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ANALYSIS_NOT_COMPLETED"));
		execution.markFailed(analysisId);
		mockMvc.perform(get(url).header("Authorization", bearer))
				.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ANALYSIS_FAILED"));

		long emptyAnalysis = startAnalysis();
		assertThat(worker.runNext()).isTrue();
		mockMvc.perform(get(recommendationsUrl(emptyAnalysis)).header("Authorization", bearer))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items").isEmpty())
				.andExpect(jsonPath("$.data.totalPages").value(0))
				.andExpect(jsonPath("$.data.totalElements").value(0));
	}

	@Test
	void separatesRequiredAndPreferredFindingsWithoutChangingStoredAnalysisOrTopRanking() throws Exception {
		long scholarship = addScholarship("separated-findings", "READY");
		setSourceText(scholarship, "GPA 기준 3.50 이상 4.5 만점; 휴학; 필수 휴학; 추천서 필요");
		String required = addCondition(scholarship, 1, "cumulativeGpa", "GTE", "3.50",
				"GPA 기준 3.50 이상 4.5 만점", true);
		String requiredNonNumeric = addCondition(scholarship, 1, "enrollmentStatus", "EQ", "\"ON_LEAVE\"",
				"필수 휴학", true);
		String preferred = addCondition(scholarship, 1, "enrollmentStatus", "EQ", "\"ON_LEAVE\"", "휴학", false);
		String review = addCondition(scholarship, 1, "other", "TEXT", null, "추천서 필요", false);
		long eligible = addScholarship("separated-top", "READY");
		addCondition(eligible, 1, "grade", "EQ", "3", "", true);
		String topPreferred = addCondition(eligible, 1, "grade", "GTE", "4", "", false);
		String topPreferredReview = addCondition(eligible, 1, "other", "TEXT", null, "추천서", false);
		long id = startAnalysis();
		addVersion(scholarship, 2);
		jdbc.update("""
				insert into scholarship_conditions
				    (scholarship_id, version, condition_id, field_name, operator, expected_value,
				     description, is_required, source_quote)
				select scholarship_id, 2, condition_id, field_name, operator, expected_value,
				       description, not is_required, source_quote
				from scholarship_conditions where scholarship_id = ? and version = 1
				""", scholarship);
		assertThat(worker.runNext()).isTrue();
		assertThat(queryResult(id, scholarship, "unmet_conditions")).contains(required, preferred);
		assertThat(queryResult(id, scholarship, "unresolved_conditions")).contains(review);
		assertThat(queryResult(id, eligible, "unmet_conditions")).contains(topPreferred);
		assertThat(queryResult(id, eligible, "unresolved_conditions")).contains(topPreferredReview);

		String bearer = authorization(userId, UserRole.USER);
		mockMvc.perform(get(recommendationsUrl(id)).header("Authorization", bearer))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items[?(@.scholarshipId == '%s')].unmetConditions[0,1].conditionId"
						.formatted(scholarship), containsInAnyOrder(required, requiredNonNumeric)))
				.andExpect(jsonPath("$.data.items[?(@.scholarshipId == '%s')].unresolvedConditions[0].conditionId"
						.formatted(scholarship)).isEmpty())
				.andExpect(jsonPath("$.data.items[?(@.scholarshipId == '%s')].reasons[0]".formatted(eligible),
						contains("필수 자격조건을 충족했습니다.")))
				.andExpect(jsonPath("$.data.items[?(@.scholarshipId == '%s')].unmetConditions[0]".formatted(eligible))
						.isEmpty())
				.andExpect(jsonPath("$.data.items[?(@.scholarshipId == '%s')].unresolvedConditions[0]".formatted(eligible))
						.isEmpty());
		mockMvc.perform(get(recommendationsUrl(id) + "/top").header("Authorization", bearer))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items[*].scholarshipId", contains(Long.toString(eligible))))
				.andExpect(jsonPath("$.data.items[0].reasons", contains("필수 자격조건을 충족했습니다.")))
				.andExpect(jsonPath("$.data.items[0].unmetConditions").isEmpty())
				.andExpect(jsonPath("$.data.items[0].unresolvedConditions").isEmpty());

		mockMvc.perform(get(evidenceUrl(id, scholarship)).header("Authorization", bearer))
				.andExpect(status().isOk())
				.andExpect(header().string("Cache-Control", "no-store"))
				.andExpect(jsonPath("$.data.scholarshipVersion").value(1))
				.andExpect(jsonPath("$.data.evidenceStatus").value("AVAILABLE"))
				.andExpect(jsonPath("$.data.items[?(@.conditionId == '%s')].required".formatted(required), contains(true)))
				.andExpect(jsonPath("$.data.items[?(@.conditionId == '%s')].required".formatted(preferred), contains(false)))
				.andExpect(jsonPath("$.data.items[?(@.conditionId == '%s')].required".formatted(review), contains(false)))
				.andExpect(jsonPath("$.data.requiredConditions[?(@.conditionId == '%s')].gap".formatted(required),
						contains(0.2)))
				.andExpect(jsonPath("$.data.requiredConditions[?(@.conditionId == '%s')].actualValue"
						.formatted(requiredNonNumeric), contains("ENROLLED")))
				.andExpect(jsonPath("$.data.preferredConditions[*].conditionId",
						contains(Stream.of(preferred, review).sorted().toArray(String[]::new))))
				.andExpect(jsonPath("$.data.preferredConditions[?(@.conditionId == '%s')].actualValue"
						.formatted(preferred), contains("ENROLLED")))
				.andExpect(jsonPath("$.data.preferredConditions[?(@.conditionId == '%s')].reasonCode"
						.formatted(review), contains("UNSUPPORTED_RULE")));
		mockMvc.perform(get(evidenceUrl(id, eligible)).header("Authorization", bearer))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.preferredConditions[*].conditionId",
						contains(Stream.of(topPreferred, topPreferredReview).sorted().toArray(String[]::new))))
				.andExpect(jsonPath("$.data.requiredConditions").isEmpty());
	}

	@Test
	void sortsOnlyTextFindingsByPriorityFromTheAnalyzedVersion() throws Exception {
		long scholarship = addScholarship("ranked-evidence", "READY");
		String first = addCondition(scholarship, 1, "other", "TEXT", null, "추천서 필요", true);
		String tiedPreviousGpa = addRankedTextFixture(scholarship, 1, "previousSemesterGpa", true);
		String tiedCumulativeGpa = addRankedTextFixture(scholarship, 2, "cumulativeGpa", true);
		String tiedEnrollment = addRankedTextFixture(scholarship, 3, "enrollmentStatus", true);
		String unranked = addRankedTextFixture(scholarship, 4, "other", true);
		String structured = addCondition(scholarship, 1, "grade", "GTE", "4", "", true, evidenceConditionId(5));
		String preferredOther = addRankedTextFixture(scholarship, 6, "other", false);
		String preferredGrade = addRankedTextFixture(scholarship, 7, "grade", false);
		String preferredUnranked = addRankedTextFixture(scholarship, 8, "other", false);
		jdbc.update("""
				update scholarship_conditions
				set priority = case when condition_id = ? then 0 when condition_id in (?, ?) then 1 else 2 end
				where scholarship_id = ? and version = 1 and condition_id in (?, ?, ?, ?, ?, ?, ?)
				""", structured, first, preferredOther, scholarship, structured, first, preferredOther,
				preferredGrade, tiedEnrollment, tiedPreviousGpa, tiedCumulativeGpa);
		jdbc.update("update scholarship_conditions set priority = 1 where scholarship_id = ? and condition_id = ?",
				scholarship, preferredGrade);
		long id = startAnalysis();
		addVersion(scholarship, 2);
		jdbc.update("""
				insert into scholarship_conditions
				    (scholarship_id, version, condition_id, field_name, operator, expected_value,
				     description, is_required, source_quote, priority)
				select scholarship_id, 2, condition_id, field_name, operator, expected_value,
				       description, is_required, source_quote, case when condition_id = ? then 0 else null end
				from scholarship_conditions where scholarship_id = ? and version = 1
				""", unranked, scholarship);
		assertThat(worker.runNext()).isTrue();

		mockMvc.perform(get(evidenceUrl(id, scholarship)).header("Authorization", authorization(userId, UserRole.USER)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.scholarshipVersion").value(1))
				.andExpect(jsonPath("$.data.requiredConditions[*].conditionId",
						contains(first, tiedEnrollment, tiedPreviousGpa, tiedCumulativeGpa, unranked, structured)))
				.andExpect(jsonPath("$.data.preferredConditions[*].conditionId",
						contains(preferredGrade, preferredOther, preferredUnranked)))
				.andExpect(jsonPath("$.data.requiredConditions[?(@.conditionId == '%s')].gap"
						.formatted(structured), contains(1)));
	}

	@Test
	void ordersEveryFieldAndPlacesUnknownAndMissingConditionIdsLast() throws Exception {
		long scholarship = addScholarship("all-evidence-fields", "READY");
		List<String> fields = List.of("enrollmentStatus", "grade", "cumulativeGpa", "previousSemesterGpa",
				"incomeBracket", "residenceAddress", "department", "age", "volunteerHours", "gender", "other");
		var findings = new ArrayList<ConditionResult>();
		var expected = new ArrayList<String>();
		for (int index = 0; index < fields.size(); index++) {
			String conditionId = evidenceConditionId(fields.size() - index);
			addCondition(scholarship, 1, fields.get(index), "TEXT", null, "", true, conditionId);
			findings.add(new ConditionResult(conditionId, fields.get(index), true, null, "확인", null, null,
					ConditionReason.UNSUPPORTED_RULE, "확인"));
			expected.add(conditionId);
		}
		// The two GPA fields share a group, so their IDs determine their relative order.
		expected.set(2, evidenceConditionId(8));
		expected.set(3, evidenceConditionId(9));
		jdbc.update("update scholarship_conditions set priority = 1 where scholarship_id = ?", scholarship);
		long id = startAnalysis();
		assertThat(worker.runNext()).isTrue();
		findings.add(new ConditionResult(null, "other", true, null, "확인", null, null,
				ConditionReason.REQUIREMENTS_INCOMPLETE, "확인"));
		findings.add(new ConditionResult("missing-condition", "grade", true, null, "확인", null, null,
				ConditionReason.UNSUPPORTED_RULE, "확인"));
		jdbc.update("update analysis_items set unresolved_conditions = ? FORMAT JSON where analysis_id = ? and scholarship_id = ?",
				json.writeValueAsString(findings), id, scholarship);
		expected.add("missing-condition");

		mockMvc.perform(get(evidenceUrl(id, scholarship)).header("Authorization", authorization(userId, UserRole.USER)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.requiredConditions[0:12].conditionId",
						contains(expected.toArray(String[]::new))))
				.andExpect(jsonPath("$.data.requiredConditions[12].conditionId").value(nullValue()))
				.andExpect(jsonPath("$.data.requiredConditions.length()").value(13))
				.andExpect(jsonPath("$.data.preferredConditions").isEmpty());
	}

	@Test
	void evidenceLookupReturnsStoredAiOpinionsByCondition() throws Exception {
		long scholarship = addScholarship("ai-evidence", "READY");
		long id = startAnalysis();
		assertThat(worker.runNext()).isTrue();
		jdbc.update("update analysis_items set unresolved_conditions = ? FORMAT JSON where analysis_id = ? and scholarship_id = ?",
				"""
				[
				  {"conditionId":"condition-a","field":"grade","required":true,"actualValue":null,"expectedDescription":"check",
				    "gap":null,"unit":null,"reasonCode":"UNSUPPORTED_RULE","message":"review","aiOpinion":{"status":"MET","reason":"possible",
				    "evidence":[{"quote":"notice quote","sourceLocation":{"documentId":null,"page":null,"section":null}}]}},
				  {"conditionId":"condition-b","field":"grade","required":false,"actualValue":null,"expectedDescription":"check",
				    "gap":null,"unit":null,"reasonCode":"UNSUPPORTED_RULE","message":"review","aiOpinion":{"status":"NEEDS_REVIEW","reason":"unknown","evidence":[]}},
				  {"conditionId":"condition-c","field":"grade","required":true,"actualValue":null,"expectedDescription":"check",
				    "gap":null,"unit":null,"reasonCode":"UNSUPPORTED_RULE","message":"review"}
				]
				""", id, scholarship);
		mockMvc.perform(get(evidenceUrl(id, scholarship)).header("Authorization", authorization(userId, UserRole.USER)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.evidenceStatus").value("UNAVAILABLE"))
				.andExpect(jsonPath("$.data.aiOpinions.condition-a.status").value("MET"))
				.andExpect(jsonPath("$.data.aiOpinions.condition-a.reason").value("possible"))
				.andExpect(jsonPath("$.data.aiOpinions.condition-a.evidence[0].quote").value("notice quote"))
				.andExpect(jsonPath("$.data.aiOpinions.condition-b.status").value("NEEDS_REVIEW"))
				.andExpect(jsonPath("$.data.requiredConditions[0].aiOpinion.status").value("MET"))
				.andExpect(jsonPath("$.data.preferredConditions[0].conditionId").value("condition-b"))
				.andExpect(jsonPath("$.data.preferredConditions[0].aiOpinion.status").value("NEEDS_REVIEW"))
				.andExpect(jsonPath("$.data.aiOpinions.condition-c").doesNotExist());
	}

	@Test
	void returnsPinnedSourcesAndDocumentsWhenEvidenceIsUnavailable() throws Exception {
		long scholarship = addScholarship("no-evidence", "READY");
		long originalDocument = addDocument(scholarship, 1, "기존 원본.pdf", OriginalFileType.PDF, "a");
		long id = startAnalysis();
		addVersion(scholarship, 2);
		addDocument(scholarship, 2, "수정 원본.hwp", OriginalFileType.HWP, "b");
		jdbc.update("update scholarship_versions set source_url = ? where scholarship_id = ? and version = 2",
				"https://example.test/new-notice", scholarship);
		assertThat(worker.runNext()).isTrue();

		mockMvc.perform(get(evidenceUrl(id, scholarship)).header("Authorization", authorization(userId, UserRole.USER)))
				.andExpect(status().isOk())
				.andExpect(header().string("Cache-Control", "no-store"))
				.andExpect(jsonPath("$.meta.requestId").isString())
				.andExpect(jsonPath("$.data.analysisId").value(Long.toString(id)))
				.andExpect(jsonPath("$.data.scholarshipId").value(Long.toString(scholarship)))
				.andExpect(jsonPath("$.data.scholarshipVersion").value(1))
				.andExpect(jsonPath("$.data.sourceUrl").value("https://example.test/notice"))
				.andExpect(jsonPath("$.data.evidenceStatus").value("UNAVAILABLE"))
				.andExpect(jsonPath("$.data.message").isNotEmpty())
				.andExpect(jsonPath("$.data.items").isEmpty())
				.andExpect(jsonPath("$.data.documents[*].documentId", contains(Long.toString(originalDocument))))
				.andExpect(jsonPath("$.data.documents[0].fileName").value("기존 원본.pdf"))
				.andExpect(jsonPath("$.data.documents[0].fileType").value("PDF"))
				.andExpect(jsonPath("$.data.documents[0].bucket").doesNotExist())
				.andExpect(jsonPath("$.data.documents[0].key").doesNotExist());
	}

	@Test
	void storesEvaluatedEvidenceFromThePinnedVersionAndReturnsItThroughTheApi() throws Exception {
		long scholarship = addScholarship("worker-evidence", "READY");
		long document = addDocument(scholarship, 1, "공고 원본.pdf", OriginalFileType.PDF, "e");
		// A matching line in the announcement body does not verify the quote attributed to its attachment.
		setSourceText(scholarship, "<p>3학년&nbsp; 학생</p><p>추천서를 제출해야 합니다.</p><p>4학년 이상</p>");
		addCondition(scholarship, 1, "grade", "EQ", "3", "3학년 학생", true);
		var missingGrade = addCondition(scholarship, 1, "grade", "GTE", "4", "4학년 이상", true);
		addCondition(scholarship, 1, "other", "TEXT", null, "추천서를 제출해야 합니다.", true);
		jdbc.update("""
				update scholarship_conditions set source_document_id = ?, source_page = 2, source_section = '지원 자격'
				where scholarship_id = ? and version = 1 and condition_id = ?
				""", document, scholarship, missingGrade);
		long partial = addScholarship("worker-partial-evidence", "READY");
		setSourceText(partial, "3학년 학생");
		addCondition(partial, 1, "grade", "EQ", "3", "3학년 학생", true);
		addCondition(partial, 1, "other", "TEXT", null, "본문에 없는 인용", true);
		long bodyOnly = addScholarship("worker-verified-body-evidence", "READY");
		setSourceText(bodyOnly, "<p>3학년&nbsp; 학생</p>");
		addCondition(bodyOnly, 1, "grade", "EQ", "3", "3학년 학생", true);
		long id = startAnalysis();
		var editor = users.save(User.create("admin-evidence@example.test", "test-hash",
				UserRole.ADMIN, "관리자", clock.instant(), false));
		mockMvc.perform(patch("/api/v1/admin/scholarships/" + scholarship)
						.header("Authorization", authorization(editor.getId().toString(), UserRole.ADMIN))
						.contentType("application/json").content("""
								{"version":1,"requirements":[{"field":"grade","operator":"GTE","expectedValue":5,
								  "description":"새 공고 조건","required":true,"sourceQuote":"새 공고 조건"}]}
								"""))
				.andExpect(status().isOk()).andExpect(jsonPath("$.data.version").value(2));
		assertThat(worker.runNext()).isTrue();
		assertThat(worker.runNext()).isFalse();

		var bearer = authorization(userId, UserRole.USER);
		mockMvc.perform(get(evidenceUrl(id, scholarship)).header("Authorization", bearer))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.scholarshipVersion").value(1))
				.andExpect(jsonPath("$.data.evidenceStatus").value("PARTIAL"))
				.andExpect(jsonPath("$.data.message").isNotEmpty())
				.andExpect(jsonPath("$.data.items[*].quote",
						containsInAnyOrder("3학년 학생", "4학년 이상", "추천서를 제출해야 합니다.")))
				.andExpect(jsonPath("$.data.items[*].explanation", containsInAnyOrder(
						"저장된 학생 정보가 공고의 조건을 충족합니다.",
						"저장된 학생 정보가 공고의 조건을 충족하지 않습니다. 첨부파일의 인용 문장은 원문에서 직접 확인해 주세요.",
						"공고 원문에서 조건을 직접 확인해 주세요.")))
				.andExpect(jsonPath("$.data.items[?(@.conditionId == '%s')].documentId".formatted(missingGrade),
						contains(Long.toString(document))))
				.andExpect(jsonPath("$.data.items[?(@.conditionId == '%s')].page".formatted(missingGrade), contains(2)))
				.andExpect(jsonPath("$.data.items[?(@.conditionId == '%s')].section".formatted(missingGrade),
						contains("지원 자격")));
		mockMvc.perform(get(evidenceUrl(id, partial)).header("Authorization", bearer))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.evidenceStatus").value("PARTIAL"))
				.andExpect(jsonPath("$.data.message").isNotEmpty())
				.andExpect(jsonPath("$.data.items[*].quote", contains("3학년 학생")));
		mockMvc.perform(get(evidenceUrl(id, bodyOnly)).header("Authorization", bearer))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.evidenceStatus").value("AVAILABLE"))
				.andExpect(jsonPath("$.data.message").value(nullValue()))
				.andExpect(jsonPath("$.data.items[*].quote", contains("3학년 학생")));

		long newAnalysis = startAnalysis();
		assertThat(worker.runNext()).isTrue();
		mockMvc.perform(get(evidenceUrl(newAnalysis, scholarship)).header("Authorization", bearer))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.scholarshipVersion").value(2))
				.andExpect(jsonPath("$.data.items").isEmpty());
		assertThat(queryResult(newAnalysis, scholarship, "eligibility_status")).isEqualTo("INELIGIBLE");
	}

	private void setSourceText(long scholarship, String text) {
		jdbc.update("update scholarship_versions set source_text = ? where scholarship_id = ? and version = 1",
				text, scholarship);
	}

	@Test
	void returnsOnlyStoredEvidenceForTheRequestedAnalysisAndScholarship() throws Exception {
		long scholarship = addScholarship("stored-evidence", "READY");
		long document = addDocument(scholarship, 1, "지원안내.pdf", OriginalFileType.PDF, "a");
		String condition = addCondition(scholarship, 1, "grade", "EQ", "3", "", true);
		long partial = addScholarship("partial-evidence", "READY");
		String partialCondition = addCondition(partial, 1, "other", "TEXT", null, "", true);
		long id = startAnalysis();
		long otherAnalysis = startAnalysis();
		assertThat(worker.runNext()).isTrue();
		assertThat(worker.runNext()).isTrue();

		addEvidence(id, scholarship, condition, document, 2, "지원 자격", "3학년 학생");
		addEvidence(id, scholarship, condition, null, null, null, "게시글의 지원 대상");
		addEvidence(otherAnalysis, scholarship, condition, document, 5, null, "다른 분석 인용");
		addEvidence(id, partial, partialCondition, null, null, null, "추가 서류 안내");
		setEvidenceStatus(id, scholarship, "AVAILABLE", null);
		setEvidenceStatus(id, partial, "PARTIAL", "추천서 조건의 근거는 확인되지 않았습니다.");
		var bearer = authorization(userId, UserRole.USER);
		mockMvc.perform(get(evidenceUrl(id, scholarship)).header("Authorization", bearer))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.evidenceStatus").value("AVAILABLE"))
				.andExpect(jsonPath("$.data.message").value(nullValue()))
				.andExpect(jsonPath("$.data.items[*].quote", contains("3학년 학생", "게시글의 지원 대상")))
				.andExpect(jsonPath("$.data.items[0].conditionId").value(condition))
				.andExpect(jsonPath("$.data.items[0].required").value(true))
				.andExpect(jsonPath("$.data.items[0].documentId").value(Long.toString(document)))
				.andExpect(jsonPath("$.data.items[0].page").value(2))
				.andExpect(jsonPath("$.data.items[0].section").value("지원 자격"))
				.andExpect(jsonPath("$.data.items[0].explanation").value("판정에 사용한 조건입니다."))
				.andExpect(jsonPath("$.data.items[0].sourceUrl").value("https://example.test/evidence"))
				.andExpect(jsonPath("$.data.items[1].documentId").value(nullValue()))
				.andExpect(jsonPath("$.data.items[1].page").value(nullValue()));
		mockMvc.perform(get(evidenceUrl(id, partial)).header("Authorization", bearer))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.evidenceStatus").value("PARTIAL"))
				.andExpect(jsonPath("$.data.message").value("추천서 조건의 근거는 확인되지 않았습니다."))
				.andExpect(jsonPath("$.data.items[*].quote", contains("추가 서류 안내")))
				.andExpect(jsonPath("$.data.documents").isEmpty());

		setEvidenceStatus(otherAnalysis, partial, "AVAILABLE", null);
		mockMvc.perform(get(evidenceUrl(otherAnalysis, partial)).header("Authorization", bearer))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.evidenceStatus").value("UNAVAILABLE"))
				.andExpect(jsonPath("$.data.items").isEmpty())
				.andExpect(jsonPath("$.data.message").isNotEmpty());
	}

	@Test
	void onlyAllowsEvidenceForOwnedCompletedIncludedScholarships() throws Exception {
		long scholarship = addScholarship("authorized-evidence", "READY");
		long excluded = addScholarship("excluded-evidence", "PENDING");
		long id = startAnalysis();
		var url = evidenceUrl(id, scholarship);
		var bearer = authorization(userId, UserRole.USER);
		var other = users.save(User.create("other-" + UUID.randomUUID() + "@example.test", "test-hash",
				UserRole.USER, "테스트", clock.instant(), false));

		mockMvc.perform(get(url)).andExpect(status().isUnauthorized());
		mockMvc.perform(get(url).header("Authorization", authorization(userId, UserRole.ADMIN)))
				.andExpect(status().isForbidden());
		mockMvc.perform(get(url).header("Authorization", authorization(other.getId().toString(), UserRole.USER)))
				.andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
		mockMvc.perform(get(url).header("Authorization", bearer))
				.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ANALYSIS_NOT_COMPLETED"));

		assertThat(execution.claimNext()).contains(id);
		mockMvc.perform(get(url).header("Authorization", bearer))
				.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ANALYSIS_NOT_COMPLETED"));
		execution.markFailed(id);
		mockMvc.perform(get(url).header("Authorization", bearer))
				.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ANALYSIS_FAILED"));

		long completed = startAnalysis();
		assertThat(worker.runNext()).isTrue();
		mockMvc.perform(get(evidenceUrl(completed, excluded)).header("Authorization", bearer))
				.andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
		mockMvc.perform(get(evidenceUrl(completed, Long.MAX_VALUE)).header("Authorization", bearer))
				.andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
		mockMvc.perform(get(evidenceUrl(Long.MAX_VALUE, scholarship)).header("Authorization", bearer))
				.andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
	}

	private long addDocument(long scholarship, int version, String name, OriginalFileType type, String digestChar) {
		var attachment = new StoredAttachment(name, URI.create("https://example.test/file"), type, digestChar.repeat(64),
				128, "test-bucket", "private/" + digestChar, null);
		long id = documents.save(new ScholarshipDocument(scholarship, attachment, clock.instant())).getId();
		versionDocuments.save(new VersionDocument(scholarship, version, id));
		return id;
	}

	private void addEvidence(long analysis, long scholarship, String condition, Long document, Integer page,
			String section, String quote) {
		jdbc.update("""
				insert into analysis_evidence
				    (analysis_id, scholarship_id, scholarship_version, condition_id, document_id, quote,
				     explanation, page_number, section_label, source_url)
				values (?, ?, 1, ?, ?, ?, ?, ?, ?, ?)
				""", analysis, scholarship, condition, document, quote, "판정에 사용한 조건입니다.", page, section,
				"https://example.test/evidence");
	}

	private void setEvidenceStatus(long analysis, long scholarship, String status, String message) {
		jdbc.update("update analysis_items set evidence_status = ?, evidence_message = ? where analysis_id = ? and scholarship_id = ?",
				status, message, analysis, scholarship);
	}

	private static String evidenceUrl(long analysis, long scholarship) {
		return recommendationsUrl(analysis) + "/" + scholarship + "/evidence";
	}

	@Test
	void evaluatesExplicitGpaScaleWithoutTreatingIncompleteExtractionAsEligible() {
		long complete = addScholarship("complete-extraction", "READY");
		long incomplete = addScholarship("incomplete-extraction", "READY");
		for (long scholarship : List.of(complete, incomplete)) {
			addCondition(scholarship, 1, "cumulativeGpa", "GTE", "3.2",
					"전체평점 4.5 만점 기준 3.2 이상(4.3 만점 기준 3.0 이상)", true);
			jdbc.update("update scholarship_conditions set gpa_scale = 4.5 where scholarship_id = ?", scholarship);
			jdbc.update("update scholarship_versions set requirements_complete = ? where scholarship_id = ?",
					scholarship == complete ? 1 : 0, scholarship);
		}
		long id = startAnalysis();
		assertThat(worker.runNext()).isTrue();
		assertThat(queryResult(id, complete, "eligibility_status")).isEqualTo("ELIGIBLE");
		assertThat(queryResult(id, incomplete, "eligibility_status")).isEqualTo("NEEDS_REVIEW");
		assertThat(queryResult(id, incomplete, "unresolved_conditions")).contains("REQUIREMENTS_INCOMPLETE");
	}

	private static String recommendationsUrl(long analysisId) {
		return "/api/v1/analyses/" + analysisId + "/recommendations";
	}

	private String authorization(String id, UserRole role) {
		return "Bearer " + tokens.createAccessToken(id, role);
	}

	@Test
	void sendsUnresolvedTextInRecommendationOrderWithoutChangingResults() {
		long lower = addScholarship("rag-lower", "READY");
		addCondition(lower, 1, "other", "TEXT", null, "추천서 필요", true);
		long eligible = addScholarship("rag-eligible-without-text", "READY");
		addCondition(eligible, 1, "grade", "GTE", "2", "", true);
		long higher = addScholarship("rag-higher", "READY");
		addCondition(higher, 1, "grade", "GTE", "2", "", true);
		addCondition(higher, 1, "other", "TEXT", null, "추천서 필요", true);

		var called = new ArrayList<Long>();
		var deadlines = new ArrayList<Long>();
		doReturn(true).when(rag).isEnabled();
		doAnswer(call -> {
			called.add(call.getArgument(0));
			deadlines.add(call.getArgument(6));
			return call.getArgument(4);
		}).when(rag).enrich(anyLong(), anyInt(), any(), anyList(), anyList(), anyString(), anyLong());

		long id = startAnalysis();
		assertThat(worker.runNext()).isTrue();

		assertThat(called).containsExactly(higher, lower);
		assertThat(deadlines).hasSize(2).containsOnly(deadlines.get(0));
		assertThat(queryResult(id, higher, "eligibility_status")).isEqualTo("NEEDS_REVIEW");
		assertThat(queryResult(id, higher, "unresolved_conditions")).contains("UNSUPPORTED_RULE");
		assertThat(analyses.findTopRecommendations(userId, Long.toString(id)).items())
				.extracting(item -> item.scholarshipId())
				.containsExactly(Long.toString(eligible), Long.toString(higher), Long.toString(lower));
	}

	private long startAnalysis() {
		return Long.parseLong(analyses.create(userId, 1).analysisId());
	}

	private long addScholarship(String key, String status) {
		long id = scholarships.save(new Scholarship(key, clock.instant())).getId();
		addVersion(id, 1);
		jdbc.update("update scholarships set processing_status = ? where scholarship_id = ?", status, id);
		return id;
	}

	private void addVersion(long id, int version) {
		Instant now = clock.instant();
		versions.save(new ScholarshipVersion(id, version, "합성 공고", "https://example.test/notice", "", "[]", now));
		jdbc.update("""
				update scholarship_versions set application_start_at = ?, application_end_at = ?
				where scholarship_id = ? and version = ?
				""", utc(now.minusSeconds(60)), utc(now.plusSeconds(3600)), id, version);
	}

	private String addRankedTextFixture(long id, int fixtureId, String field, boolean required) {
		return addCondition(id, 1, field, "TEXT", null, "공고 확인 필요", required, evidenceConditionId(fixtureId));
	}

	private static String evidenceConditionId(int fixtureId) {
		return "00000000-0000-0000-0000-%012d".formatted(fixtureId);
	}

	private String addCondition(long id, int version, String field, String operator, String value,
			String quote, boolean required) {
		return addCondition(id, version, field, operator, value, quote, required, UUID.randomUUID().toString());
	}

	private String addCondition(long id, int version, String field, String operator, String value,
			String quote, boolean required, String conditionId) {
		jdbc.update("""
				insert into scholarship_conditions
				    (scholarship_id, version, condition_id, field_name, operator, expected_value,
				     description, is_required, source_quote)
				values (?, ?, ?, ?, ?, ? FORMAT JSON, ?, ?, ?)
				""", id, version, conditionId, field, operator, value, "합성 자격조건", required, quote);
		return conditionId;
	}

	private String queryResult(long id, long scholarshipId, String column) {
		return jdbc.queryForObject("select " + column + " from analysis_items where analysis_id = ? and scholarship_id = ?",
				String.class, id, scholarshipId);
	}

	private static OffsetDateTime utc(Instant at) {
		return at.atOffset(ZoneOffset.UTC);
	}
}
