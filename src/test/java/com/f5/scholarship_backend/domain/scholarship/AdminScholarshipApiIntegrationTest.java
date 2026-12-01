package com.f5.scholarship_backend.domain.scholarship;

import java.net.URI;
import java.time.Instant;
import java.util.List;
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
import com.f5.scholarship_backend.domain.scholarship.entity.ScholarshipVersion;
import com.f5.scholarship_backend.domain.scholarship.repository.ScholarshipConditionRepository;
import com.f5.scholarship_backend.domain.scholarship.repository.ScholarshipRepository;
import com.f5.scholarship_backend.domain.scholarship.repository.ScholarshipVersionRepository;
import com.f5.scholarship_backend.domain.user.enums.UserRole;
import com.f5.scholarship_backend.global.security.JwtTokenProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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
	@MockitoBean private OriginalDocumentAccess access;

	@AfterEach
	void cleanFixtures() {
		for (String table : List.of("scholarship_conditions", "version_documents", "scholarship_documents",
				"scholarship_versions", "scholarships")) {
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
