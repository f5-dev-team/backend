package com.f5.scholarship_backend.domain.scholarship.dto;

import java.time.OffsetDateTime;
import java.util.List;
import io.swagger.v3.oas.annotations.media.Schema;

public record AdminScholarshipListResponse(List<ScholarshipSummary> items, int page, int size, long totalElements,
		long totalPages) {
	public record ScholarshipSummary(
			String scholarshipId,
			String title,
			String sourceUrl,
			OffsetDateTime collectedAt,
			String processingStatus,
			@Schema(nullable = true) OffsetDateTime applicationEndAt,
			int version
	) { }
}
