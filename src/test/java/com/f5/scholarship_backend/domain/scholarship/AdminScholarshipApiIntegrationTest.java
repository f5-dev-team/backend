package com.f5.scholarship_backend.domain.scholarship;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import com.f5.scholarship_backend.domain.crawl.model.CrawledPost;
import com.f5.scholarship_backend.domain.crawl.repository.CrawlStateRepository;
import com.f5.scholarship_backend.domain.crawl.service.LeaseManager;
import com.f5.scholarship_backend.domain.crawl.service.ScholarshipCollector;
import com.f5.scholarship_backend.domain.document.client.DocumentException;
import com.f5.scholarship_backend.domain.document.entity.ScholarshipDocument;
import com.f5.scholarship_backend.domain.document.entity.VersionDocument;
import com.f5.scholarship_backend.domain.document.enums.OriginalFileType;
import com.f5.scholarship_backend.domain.document.model.StoredAttachment;
import com.f5.scholarship_backend.domain.document.repository.ScholarshipDocumentRepository;
import com.f5.scholarship_backend.domain.document.repository.VersionDocumentRepository;
import com.f5.scholarship_backend.domain.document.storage.OriginalDocumentAccess;
import com.f5.scholarship_backend.domain.scholarship.entity.Scholarship;
import com.f5.scholarship_backend.domain.scholarship.entity.ScholarshipCondition;
import com.f5.scholarship_backend.domain.scholarship.entity.ScholarshipNoticeType;
import com.f5.scholarship_backend.domain.scholarship.entity.ScholarshipNoticeClassification.Source;
import com.f5.scholarship_backend.domain.scholarship.entity.ScholarshipVersion;
import com.f5.scholarship_backend.domain.scholarship.repository.ScholarshipConditionRepository;
import com.f5.scholarship_backend.domain.scholarship.repository.ScholarshipRepository;
import com.f5.scholarship_backend.domain.scholarship.repository.ScholarshipNoticeClassificationRepository;
import com.f5.scholarship_backend.domain.scholarship.service.ScholarshipNoticeClassificationService;
import com.f5.scholarship_backend.domain.scholarship.service.ScholarshipNoticeClassificationService.ApplyResult;
import com.f5.scholarship_backend.domain.scholarship.repository.ScholarshipVersionRepository;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:adminScholarshipTest")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AdminScholarshipApiIntegrationTest {
	private static final String ROOT = "/api/v1/admin/scholarships";
	private static final Instant COLLECTED = Instant.parse("2026-11-20T09:00:00Z");
	private static final Instant EXPIRES = Instant.parse("2026-11-28T09:05:00Z");

	@Autowired private MockMvc mvc;
	@Autowired private JwtTokenProvider tokens;
	@Autowired private JdbcTemplate jdbc;
	@Autowired private ScholarshipRepository scholarships;
	@Autowired private ScholarshipVersionRepository versions;
	@Autowired private ScholarshipConditionRepository conditions;
	@Autowired private ScholarshipDocumentRepository documents;
	@Autowired private VersionDocumentRepository links;
	@Autowired private UserRepository users;
	@Autowired private ScholarshipCollector collector;
	@Autowired private CrawlStateRepository crawlState;
	@Autowired private LeaseManager leases;
	@Autowired private ScholarshipNoticeClassificationRepository noticeClassifications;
	@Autowired private ScholarshipNoticeClassificationService noticeClassificationService;
	@MockitoBean private OriginalDocumentAccess access;

	@AfterEach
	void cleanFixtures() {
		for (String table : List.of("scholarship_conditions", "version_documents", "scholarship_documents",
				"scholarship_notice_classifications", "scholarship_versions", "scholarship_crawl_state", "scholarships", "users")) {
			jdbc.update("delete from " + table);
		}
	}

	@Test
	void listsLatestVersionsInStableOrderAndFiltersBeforePagination() throws Exception {
		long ready = create("ready", "예전 제목", "READY");
		version(ready, 2, "최신 Merit %_ 공고");
		long failed = create("failed", "다른 공고", "FAILED");
		var admin = token(UserRole.ADMIN);
		mvc.perform(get(ROOT).param("page", "0").param("size", "1").header("Authorization", admin))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items[0].scholarshipId").value(Long.toString(failed)))
				.andExpect(jsonPath("$.data.items[0].processingStatus").value("FAILED"))
				.andExpect(jsonPath("$.data.totalElements").value(2))
				.andExpect(jsonPath("$.data.totalPages").value(2));
		mvc.perform(get(ROOT).param("keyword", "merit %_").param("processingStatus", "READY")
						.header("Authorization", admin))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items[0].scholarshipId").value(Long.toString(ready)))
				.andExpect(jsonPath("$.data.items[0].title").value("최신 Merit %_ 공고"))
				.andExpect(jsonPath("$.data.items[0].version").value(2))
				.andExpect(jsonPath("$.data.totalElements").value(1));
		mvc.perform(get(ROOT).param("keyword", Long.toString(failed)).header("Authorization", admin))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items[0].scholarshipId").value(Long.toString(failed)))
				.andExpect(jsonPath("$.data.totalElements").value(1));
		mvc.perform(get(ROOT).param("keyword", "예전 제목").header("Authorization", admin))
				.andExpect(status().isOk()).andExpect(jsonPath("$.data.items").isEmpty());
		mvc.perform(get(ROOT).param("page", Integer.toString(Integer.MAX_VALUE)).header("Authorization", admin))
				.andExpect(status().isOk()).andExpect(jsonPath("$.data.items").isEmpty())
				.andExpect(jsonPath("$.data.totalElements").value(2));
		mvc.perform(get(ROOT).param("size", "101").header("Authorization", admin))
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
		mvc.perform(get(ROOT).param("processingStatus", "UNKNOWN").header("Authorization", admin))
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
	}

	@Test
	void showsOnlyLatestVersionConditionsAndFilesIncludingProcessingFailures() throws Exception {
		long id = create("detail", "과거 공고", "FAILED");
		version(id, 2, "최신 공고");
		condition(id, 1, "과거 조건", "2");
		var condition = condition(id, 2, "현재 조건", "3");
		document(id, 1, "이전 원본.pdf", "a");
		long current = document(id, 2, "최신 원본.pdf", "b");
		mvc.perform(get(ROOT + "/" + id).header("Authorization", token(UserRole.ADMIN)))
				.andExpect(status().isOk())
				.andExpect(header().string("Cache-Control", "no-store"))
				.andExpect(jsonPath("$.meta.requestId").isString())
				.andExpect(jsonPath("$.data.title").value("최신 공고"))
				.andExpect(jsonPath("$.data.version").value(2))
				.andExpect(jsonPath("$.data.processingStatus").value("FAILED"))
				.andExpect(jsonPath("$.data.processingError.code").value("CONDITION_EXTRACTION_FAILED"))
				.andExpect(jsonPath("$.data.requirements.length()").value(1))
				.andExpect(jsonPath("$.data.requirements[0].conditionId").value(condition.getConditionId()))
				.andExpect(jsonPath("$.data.requirements[0].expectedValue").value(3))
				.andExpect(jsonPath("$.data.documents.length()").value(1))
				.andExpect(jsonPath("$.data.documents[0].documentId").value(Long.toString(current)))
				.andExpect(jsonPath("$.data.documents[0].key").doesNotExist())
				.andExpect(jsonPath("$.data.documents[0].bucket").doesNotExist());
		long pending = create("pending", "대기 공고", "PENDING");
		mvc.perform(get(ROOT + "/" + pending).header("Authorization", token(UserRole.ADMIN)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.processingError").value(nullValue()))
				.andExpect(jsonPath("$.data.requirements").isEmpty());
		mvc.perform(get(ROOT + "/invalid").header("Authorization", token(UserRole.ADMIN)))
				.andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
		mvc.perform(get(ROOT + "/" + Long.MAX_VALUE).header("Authorization", token(UserRole.ADMIN)))
				.andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
	}

	@Test
	void requiresAdminAndRejectsAnotherScholarshipsDocumentBeforeSigning() throws Exception {
		long id = create("protected", "보호 공고", "READY");
		long other = create("other", "다른 공고", "PENDING");
		long original = document(id, 1, "원본.pdf", "c");
		for (String path : List.of(ROOT, ROOT + "/" + id, documentPath(id, original))) {
			mvc.perform(get(path)).andExpect(status().isUnauthorized());
			mvc.perform(get(path).header("Authorization", token(UserRole.USER))).andExpect(status().isForbidden());
		}
		mvc.perform(get(documentPath(other, original)).header("Authorization", token(UserRole.ADMIN)))
				.andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
		verifyNoInteractions(access);
	}

	@Test
	void studentsSeeTheLatestDetailAndOriginalsWithoutAdminProcessingErrors() throws Exception {
		long id = create("student-detail", "이전 공고", "FAILED");
		version(id, 2, "최신 공고");
		condition(id, 1, "예전 조건", "2");
		var latestCondition = condition(id, 2, "최신 조건", "3");
		document(id, 1, "이전 원본.pdf", "f");
		long latestDocument = document(id, 2, "최신 원본.pdf", "a");
		var path = "/api/v1/scholarships/" + id;
		var student = token(UserRole.USER);

		mvc.perform(get(path).header("Authorization", student)).andExpect(status().isOk())
				.andExpect(header().string("Cache-Control", "no-store"))
				.andExpect(jsonPath("$.meta.requestId").isString())
				.andExpect(jsonPath("$.data.scholarshipId").value(Long.toString(id)))
				.andExpect(jsonPath("$.data.title").value("최신 공고"))
				.andExpect(jsonPath("$.data.version").value(2))
				.andExpect(jsonPath("$.data.processingStatus").value("FAILED"))
				.andExpect(jsonPath("$.data.sourceUrl").value("https://example.test/version/2"))
				.andExpect(jsonPath("$.data.requirements.length()").value(1))
				.andExpect(jsonPath("$.data.requirements[0].conditionId").value(latestCondition.getConditionId()))
				.andExpect(jsonPath("$.data.documents.length()").value(1))
				.andExpect(jsonPath("$.data.documents[0].documentId").value(Long.toString(latestDocument)))
				.andExpect(jsonPath("$.data.documents[0].bucket").doesNotExist())
				.andExpect(jsonPath("$.data.documents[0].key").doesNotExist())
				.andExpect(jsonPath("$.data.processingError").doesNotExist());

		long pending = create("student-pending", "수집만 완료", "PENDING");
		mvc.perform(get("/api/v1/scholarships/" + pending).header("Authorization", student))
				.andExpect(status().isOk()).andExpect(jsonPath("$.data.processingStatus").value("PENDING"))
				.andExpect(jsonPath("$.data.applicationEndAt").value(nullValue()))
				.andExpect(jsonPath("$.data.requirements").isEmpty())
				.andExpect(jsonPath("$.data.documents").isEmpty());
		mvc.perform(get(path)).andExpect(status().isUnauthorized());
		mvc.perform(get(path).header("Authorization", token(UserRole.ADMIN))).andExpect(status().isForbidden());
		for (String missing : List.of("0", "not-an-id", Long.toString(Long.MAX_VALUE))) {
			mvc.perform(get("/api/v1/scholarships/" + missing).header("Authorization", student))
					.andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
		}
	}

	@Test
	void signsLinkedOriginalsEvenIfTheScholarshipProcessingFailed() throws Exception {
		long id = create("failed-access", "추출 실패 공고", "FAILED");
		long original = document(id, 1, "원본.pdf", "d");
		var admin = token(UserRole.ADMIN);
		when(access.issue("test-bucket", "originals/d", "s3-version"))
				.thenReturn(new OriginalDocumentAccess.AccessUrl("https://example.test/signed", EXPIRES))
				.thenThrow(DocumentException.storage());
		mvc.perform(get(documentPath(id, original)).header("Authorization", admin))
				.andExpect(status().isOk())
				.andExpect(header().string("Cache-Control", "no-store"))
				.andExpect(jsonPath("$.data.documentId").value(Long.toString(original)))
				.andExpect(jsonPath("$.data.downloadUrl").value("https://example.test/signed"))
				.andExpect(jsonPath("$.data.expiresAt").value(EXPIRES.toString()))
				.andExpect(jsonPath("$.data.sourceUrl").value("https://example.test/version/1"));
		mvc.perform(get(documentPath(id, original)).header("Authorization", admin))
				.andExpect(status().isServiceUnavailable())
				.andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));
	}

	@Test
	void editsTheLatestVersionAndPreservesOriginalLinksAndPriorConditions() throws Exception {
		long id = create("edit", "이전 제목", "READY");
		var editor = users.save(User.create("patch-admin@example.test", "hash", UserRole.ADMIN, "관리자", COLLECTED, false));
		String admin = "Bearer " + tokens.createAccessToken(editor.getId().toString(), UserRole.ADMIN);
		long original = document(id, 1, "원본.pdf", "e");
		var kept = condition(id, 1, "기존 조건", "2");
		var removed = condition(id, 1, "제외할 기존 조건", "4");
		jdbc.update("update scholarship_versions set organization = '이전 기관', requirements_complete = 1 "
				+ "where scholarship_id = ? and version = 1", id);

		update(id, admin, """
				{"version":1,"title":"정정 공고","organization":null,"requirements":[
				  {"conditionId":"%s","field":"grade","operator":"GTE","expectedValue":3,
				   "description":"수정한 조건","required":true,"sourceQuote":"기존 조건"},
				  {"field":"other","operator":"TEXT","expectedValue":null,
				   "description":"추천서 확인","required":true,"sourceQuote":null}
				]}
				""".formatted(kept.getConditionId()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.version").value(2))
				.andExpect(jsonPath("$.data.title").value("정정 공고"))
				.andExpect(jsonPath("$.data.organization").value(nullValue()))
				.andExpect(jsonPath("$.data.processingStatus").value("READY"))
				.andExpect(jsonPath("$.data.documents[0].documentId").value(Long.toString(original)))
				.andExpect(jsonPath("$.data.requirements.length()").value(2));

		var revision = versions.findById(new ScholarshipVersion.Key(id, 2)).orElseThrow();
		assertThat(revision.getOrigin()).isEqualTo("ADMIN");
		assertThat(revision.getChangedByUserId()).isEqualTo(editor.getId());
		assertThat(revision.getSourceText()).isEqualTo("<p>공고 본문</p>");
		assertThat(revision.getRequirementsComplete()).isTrue();
		assertThat(conditions.findByScholarshipIdAndVersionOrderByConditionId(id, 1))
				.extracting(ScholarshipCondition::getConditionId)
				.containsExactlyInAnyOrder(kept.getConditionId(), removed.getConditionId());
		assertThat(conditions.findByScholarshipIdAndVersionOrderByConditionId(id, 2))
				.filteredOn(condition -> condition.getConditionId().equals(kept.getConditionId()))
				.singleElement().satisfies(condition -> assertThat(condition.getExpectedValue()).isEqualTo("3"));
		assertThat(links.existsById(new VersionDocument.Key(id, 1, original))).isTrue();
		update(id, admin, """
				{"version":1,"title":"오래된 요청"}
				""").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("VERSION_CONFLICT"));

		update(id, admin, """
				{"version":2,"requirements":[]}
				""").andExpect(status().isOk()).andExpect(jsonPath("$.data.version").value(3))
				.andExpect(jsonPath("$.data.requirements").isEmpty());
		assertThat(versions.findById(new ScholarshipVersion.Key(id, 3)).orElseThrow().getRequirementsComplete()).isFalse();

		update(id, admin, """
				{"version":3,"requirements":[{"field":"grade","operator":"GTE","expectedValue":3,
				 "description":"3학년 이상","required":true,"sourceQuote":null}]}
				""").andExpect(status().isOk()).andExpect(jsonPath("$.data.version").value(4));
		assertThat(versions.findById(new ScholarshipVersion.Key(id, 4)).orElseThrow().getRequirementsComplete()).isTrue();
	}

	@Test
	void keepsTheVersionForIdenticalEditsAndRejectsInvalidPatchesAsAWhole() throws Exception {
		long id = create("patch-validation", "공고 제목", "FAILED");
		var condition = condition(id, 1, "기존 조건", "2");
		var admin = token(UserRole.ADMIN);
		update(id, admin, """
				{"version":1,"title":"공고 제목","requirements":[
				  {"conditionId":"%s","field":"grade","operator":"GTE","expectedValue":2.0,
				   "description":"기존 조건","required":true,"sourceQuote":"기존 조건"}]}
				""".formatted(condition.getConditionId())).andExpect(status().isOk())
				.andExpect(jsonPath("$.data.version").value(1))
				.andExpect(jsonPath("$.data.processingStatus").value("FAILED"));

		jdbc.update("update scholarship_versions set application_start_at = ? where scholarship_id = ?",
				java.sql.Timestamp.from(COLLECTED), id);
		update(id, null, "{\"version\":1,\"title\":\"정정\"}").andExpect(status().isUnauthorized());
		update(id, token(UserRole.USER), "{\"version\":1,\"title\":\"정정\"}").andExpect(status().isForbidden());
		String item = """
				{"conditionId":"%s","field":"grade","operator":"GTE","expectedValue":2,
				 "description":"기존 조건","required":true,"sourceQuote":"기존 조건"}
				""".formatted(condition.getConditionId());
		for (String body : List.of(
				"{\"title\":\"정정\"}", "{\"version\":1}", "{\"version\":1,\"title\":null}",
				"{\"version\":1,\"sourceUrl\":null}", "{\"version\":1,\"requirements\":null}",
				"{\"version\":1,\"applicationEndAt\":\"2026-11-19T09:00:00Z\"}",
				"{\"version\":1,\"requirements\":[" + item + "," + item + "]}",
				"{\"version\":1,\"requirements\":[" + item.replace(condition.getConditionId(), "foreign-id") + "]}",
				"{\"version\":1,\"title\":\"저장하면 안 됨\",\"requirements\":["
						+ item.replace("\"expectedValue\":2", "\"expectedValue\":\"2\"") + "]}")) {
			update(id, admin, body).andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
		}
		mvc.perform(get(ROOT + "/" + id).header("Authorization", admin)).andExpect(status().isOk())
				.andExpect(jsonPath("$.data.version").value(1)).andExpect(jsonPath("$.data.title").value("공고 제목"));
	}

	@Test
	void preservesUnrecordedCompletenessWhenConditionsAreOmitted() throws Exception {
		long id = create("unrecorded", "기존 공고", "PENDING");
		var editor = users.save(User.create("unrecorded-admin@example.test", "hash", UserRole.ADMIN, "관리자", COLLECTED, false));
		String admin = "Bearer " + tokens.createAccessToken(editor.getId().toString(), UserRole.ADMIN);

		update(id, admin, """
				{"version":1,"title":"수정 공고"}
				""").andExpect(status().isOk()).andExpect(jsonPath("$.data.version").value(2))
				.andExpect(jsonPath("$.data.processingStatus").value("PENDING"));
		assertThat(versions.findById(new ScholarshipVersion.Key(id, 2)).orElseThrow().getRequirementsComplete()).isNull();

		update(id, admin, """
				{"version":2,"requirements":[]}
				""").andExpect(status().isOk()).andExpect(jsonPath("$.data.version").value(3));
		assertThat(versions.findById(new ScholarshipVersion.Key(id, 3)).orElseThrow().getRequirementsComplete()).isFalse();
	}

	@Test
	void matchesConditionsWithoutIdsOnceAfterReservingExplicitIds() throws Exception {
		long id = create("patch-without-ids", "기존 공고", "READY");
		var first = condition(id, 1, "기존 조건", "2");
		var second = condition(id, 1, "다른 조건", "3");
		var editor = users.save(User.create("matching-admin@example.test", "hash", UserRole.ADMIN, "관리자", COLLECTED, false));
		String admin = "Bearer " + tokens.createAccessToken(editor.getId().toString(), UserRole.ADMIN);
		String firstWithoutId = """
				{"field":"grade","operator":"GTE","expectedValue":2.0,"description":"기존 조건",
				 "required":true,"sourceQuote":"기존 조건"}
				""";
		String secondWithId = """
				{"conditionId":"%s","field":"grade","operator":"GTE","expectedValue":3,"description":"다른 조건",
				 "required":true,"sourceQuote":"다른 조건"}
				""".formatted(second.getConditionId());

		update(id, admin, """
				{"version":1,"requirements":[%s,%s]}
				""".formatted(firstWithoutId, secondWithId)).andExpect(status().isOk())
				.andExpect(jsonPath("$.data.version").value(1));
		update(id, admin, """
				{"version":1,"title":"수정 공고","requirements":[%s,%s]}
				""".formatted(firstWithoutId, secondWithId)).andExpect(status().isOk())
				.andExpect(jsonPath("$.data.version").value(2));
		assertThat(conditions.findByScholarshipIdAndVersionOrderByConditionId(id, 2))
				.extracting(ScholarshipCondition::getConditionId)
				.containsExactlyInAnyOrder(first.getConditionId(), second.getConditionId());

		update(id, admin, """
				{"version":2,"requirements":[%s,%s]}
				""".formatted(firstWithoutId, firstWithoutId)).andExpect(status().isOk())
				.andExpect(jsonPath("$.data.version").value(3));
	}

	@Test
	void holdsChangedCrawlSourceAfterAnAdminEdit() throws Exception {
		var editor = users.save(User.create("crawl-admin@example.test", "hash", UserRole.ADMIN, "관리자", COLLECTED, false));
		String owner = leases.acquire();
		assertThat(owner).isNotNull();
		try {
			var url = URI.create("https://example.test/notice/edited");
			var first = new CrawledPost("edited", url, "기존 공고", "<p>장학생 선발 결과를 안내합니다.</p>", null, List.of());
			assertThat(collector.collect(first, owner)).isEqualTo("COLLECTED");
			long id = jdbc.queryForObject("select scholarship_id from scholarships where source_post_key = 'edited'", Long.class);
			var firstKey = new ScholarshipVersion.Key(id, 1);
			assertThat(noticeClassifications.findById(firstKey).orElseThrow().getNoticeType())
					.isEqualTo(ScholarshipNoticeType.RESULT);
			assertThat(noticeClassificationService.applyReviewed(id, 1, ScholarshipNoticeType.OTHER))
					.isEqualTo(ApplyResult.APPLIED);
			assertThat(noticeClassificationService.applyReviewed(id, 1, ScholarshipNoticeType.OTHER))
					.isEqualTo(ApplyResult.UNCHANGED);
			update(id, "Bearer " + tokens.createAccessToken(editor.getId().toString(), UserRole.ADMIN),
					"{\"version\":1,\"title\":\"관리자 수정본\"}").andExpect(status().isOk());
			assertThat(noticeClassificationService.applyReviewed(id, 1, ScholarshipNoticeType.RECRUITMENT))
					.isEqualTo(ApplyResult.SKIPPED);
			assertThat(noticeClassifications.findById(firstKey).orElseThrow().getNoticeType())
					.isEqualTo(ScholarshipNoticeType.OTHER);
			assertThat(noticeClassifications.findById(new ScholarshipVersion.Key(id, 2)).orElseThrow())
					.satisfies(classification -> {
						assertThat(classification.getNoticeType()).isEqualTo(ScholarshipNoticeType.RESULT);
						assertThat(classification.getSource()).isEqualTo(Source.RULE);
					});
			assertThat(collector.collect(first, owner)).isEqualTo("SKIPPED");
			var changed = new CrawledPost("edited", url, "바뀐 원문", "<p>변경 본문</p>", null, List.of());
			assertThat(collector.collect(changed, owner)).isEqualTo("HELD");
			assertThat(crawlState.findById(id).orElseThrow().isRequiresReview()).isTrue();
			assertThat(versions.findFirstByScholarshipIdOrderByVersionDesc(id).orElseThrow())
					.satisfies(latest -> {
						assertThat(latest.getVersion()).isEqualTo(2);
						assertThat(latest.getTitle()).isEqualTo("관리자 수정본");
					});
		} finally {
			leases.release(owner);
		}
	}

	private ResultActions update(long id, String authorization, String body) throws Exception {
		var request = patch(ROOT + "/" + id).contentType(MediaType.APPLICATION_JSON).content(body);
		return mvc.perform(authorization == null ? request : request.header("Authorization", authorization));
	}

	private long create(String key, String title, String status) {
		long id = scholarships.save(new Scholarship(key, COLLECTED)).getId();
		version(id, 1, title);
		if ("FAILED".equals(status)) {
			jdbc.update("""
					update scholarships set processing_status = 'FAILED', processing_error_code = 'CONDITION_EXTRACTION_FAILED',
					    processing_error_message = '공고 자격조건을 확인할 수 없습니다.' where scholarship_id = ?
					""", id);
		} else {
			jdbc.update("update scholarships set processing_status = ? where scholarship_id = ?", status, id);
		}
		return id;
	}

	private void version(long id, int version, String title) {
		versions.save(new ScholarshipVersion(id, version, title, "https://example.test/version/" + version,
				"<p>공고 본문</p>", "[]", COLLECTED.plusSeconds(version)));
	}

	private ScholarshipCondition condition(long id, int version, String description, String expected) {
		return conditions.saveAll(List.of(new ScholarshipCondition(id, version, "grade", "GTE", expected,
				description, true, description, null, null, null, null))).get(0);
	}

	private long document(long id, int version, String name, String suffix) {
		var file = new StoredAttachment(name, URI.create("https://example.test/file"), OriginalFileType.PDF,
				suffix.repeat(64), 128, "test-bucket", "originals/" + suffix, "s3-version");
		long documentId = documents.save(new ScholarshipDocument(id, file, COLLECTED)).getId();
		links.save(new VersionDocument(id, version, documentId));
		return documentId;
	}

	private String token(UserRole role) {
		return "Bearer " + tokens.createAccessToken("1", role);
	}

	private static String documentPath(long id, long document) {
		return ROOT + "/" + id + "/documents/" + document;
	}
}
