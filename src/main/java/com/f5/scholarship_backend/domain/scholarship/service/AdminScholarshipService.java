package com.f5.scholarship_backend.domain.scholarship.service;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import com.f5.scholarship_backend.domain.document.repository.VersionDocumentRepository;
import com.f5.scholarship_backend.domain.scholarship.dto.AdminScholarshipDetailResponse;
import com.f5.scholarship_backend.domain.scholarship.dto.AdminScholarshipDetailResponse.Document;
import com.f5.scholarship_backend.domain.scholarship.dto.AdminScholarshipDetailResponse.ProcessingError;
import com.f5.scholarship_backend.domain.scholarship.dto.AdminScholarshipDetailResponse.Requirement;
import com.f5.scholarship_backend.domain.scholarship.dto.AdminScholarshipListResponse;
import com.f5.scholarship_backend.domain.scholarship.dto.AdminScholarshipListResponse.ScholarshipSummary;
import com.f5.scholarship_backend.domain.scholarship.repository.ScholarshipConditionRepository;
import com.f5.scholarship_backend.domain.scholarship.repository.ScholarshipRepository;
import com.f5.scholarship_backend.domain.scholarship.repository.ScholarshipVersionRepository;
import com.f5.scholarship_backend.global.exception.BusinessException;
import com.f5.scholarship_backend.global.exception.ErrorCode;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class AdminScholarshipService {
	private static final Set<String> PROCESSING_STATUSES = Set.of("PENDING", "PROCESSING", "READY", "FAILED");
	private final ScholarshipRepository scholarships;
	private final ScholarshipVersionRepository versions;
	private final ScholarshipConditionRepository conditions;
	private final VersionDocumentRepository documents;
	private final JsonMapper json;

	public AdminScholarshipService(ScholarshipRepository scholarships, ScholarshipVersionRepository versions,
			ScholarshipConditionRepository conditions, VersionDocumentRepository documents, JsonMapper json) {
		this.scholarships = scholarships;
		this.versions = versions;
		this.conditions = conditions;
		this.documents = documents;
		this.json = json;
	}

	public AdminScholarshipListResponse findList(int page, int size, String keyword, String processingStatus) {
		if (page < 0 || size < 1 || size > 100 || keyword.length() > 255
				|| (processingStatus != null && !PROCESSING_STATUSES.contains(processingStatus))) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR);
		}
		String search = keyword.strip();
		long total = scholarships.countForAdmin(search, processingStatus);
		long totalPages = total == 0 ? 0 : (total - 1) / size + 1;
		List<ScholarshipSummary> items = page >= totalPages ? List.of()
				: scholarships.findForAdmin(search, processingStatus, PageRequest.of(page, size)).stream()
						.map(row -> new ScholarshipSummary(row.getScholarshipId().toString(), row.getTitle(), row.getSourceUrl(),
								utc(row.getCollectedAt()), row.getProcessingStatus(), utc(row.getApplicationEndAt()), row.getVersion()))
						.toList();
		return new AdminScholarshipListResponse(items, page, size, total, totalPages);
	}

	public AdminScholarshipDetailResponse findDetail(String scholarshipId) {
		long id = requireId(scholarshipId);
		var scholarship = scholarships.findById(id)
				.orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));
		var version = versions.findFirstByScholarshipIdOrderByVersionDesc(id)
				.orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));
		var requirements = conditions.findByScholarshipIdAndVersionOrderByConditionId(id, version.getVersion()).stream()
				.map(condition -> new Requirement(condition.getConditionId(), condition.getFieldName(), condition.getOperator(),
						condition.getExpectedValue() == null ? null : json.readTree(condition.getExpectedValue()),
						condition.getDescription(), condition.isRequired(), condition.getSourceQuote()))
				.toList();
		var originals = documents.findDocumentMetadata(id, version.getVersion()).stream()
				.map(document -> new Document(document.getDocumentId().toString(), document.getFileName(), document.getFileType()))
				.toList();
		var error = "FAILED".equals(scholarship.getProcessingStatus())
				? new ProcessingError(scholarship.getProcessingErrorCode(), scholarship.getProcessingErrorMessage()) : null;
		return new AdminScholarshipDetailResponse(scholarship.getId().toString(), version.getTitle(), version.getOrganization(),
				version.getDescription(), utc(version.getApplicationStartAt()), utc(version.getApplicationEndAt()),
				version.getApplicationPeriodText(), version.getSourceUrl(), requirements, originals, version.getVersion(),
				utc(version.getCreatedAt()), scholarship.getProcessingStatus(), utc(scholarship.getCollectedAt()), error);
	}

	private static long requireId(String value) {
		try {
			long id = Long.parseLong(value);
			if (id > 0) {
				return id;
			}
		} catch (NumberFormatException invalidId) {
			throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
		}
		throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
	}

	private static OffsetDateTime utc(Instant value) {
		return value == null ? null : value.atOffset(ZoneOffset.UTC);
	}
}
