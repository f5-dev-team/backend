package com.f5.scholarship_backend.domain.scholarship.service;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import com.f5.scholarship_backend.domain.document.repository.VersionDocumentRepository;
import com.f5.scholarship_backend.domain.scholarship.dto.ScholarshipDetailResponse;
import com.f5.scholarship_backend.domain.scholarship.dto.ScholarshipDetailResponse.Document;
import com.f5.scholarship_backend.domain.scholarship.dto.ScholarshipDetailResponse.Requirement;
import com.f5.scholarship_backend.domain.scholarship.entity.Scholarship;
import com.f5.scholarship_backend.domain.scholarship.repository.ScholarshipConditionRepository;
import com.f5.scholarship_backend.domain.scholarship.repository.ScholarshipRepository;
import com.f5.scholarship_backend.domain.scholarship.repository.ScholarshipVersionRepository;
import com.f5.scholarship_backend.global.exception.BusinessException;
import com.f5.scholarship_backend.global.exception.ErrorCode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class ScholarshipDetailService {
	private final ScholarshipRepository scholarships;
	private final ScholarshipVersionRepository versions;
	private final ScholarshipConditionRepository conditions;
	private final VersionDocumentRepository documents;
	private final JsonMapper json;

	public ScholarshipDetailService(ScholarshipRepository scholarships, ScholarshipVersionRepository versions,
			ScholarshipConditionRepository conditions, VersionDocumentRepository documents, JsonMapper json) {
		this.scholarships = scholarships;
		this.versions = versions;
		this.conditions = conditions;
		this.documents = documents;
		this.json = json;
	}

	public ScholarshipDetailResponse findDetail(String scholarshipId) {
		return load(requireId(scholarshipId)).response();
	}

	Detail load(long id) {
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

		var response = new ScholarshipDetailResponse(scholarship.getId().toString(), version.getTitle(),
				version.getOrganization(), version.getDescription(), utc(version.getApplicationStartAt()),
				utc(version.getApplicationEndAt()), version.getApplicationPeriodText(), version.getSourceUrl(),
				requirements, originals, version.getVersion(), utc(version.getCreatedAt()), scholarship.getProcessingStatus());
		return new Detail(scholarship, response);
	}

	static long requireId(String value) {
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


	static OffsetDateTime utc(Instant value) {
		return value == null ? null : value.atOffset(ZoneOffset.UTC);
	}

	record Detail(Scholarship scholarship, ScholarshipDetailResponse response) { }
}
