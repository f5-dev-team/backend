package com.f5.scholarship_backend.domain.scholarship.dto;

import java.time.OffsetDateTime;
import java.util.List;
import io.swagger.v3.oas.annotations.media.Schema;
import tools.jackson.databind.JsonNode;

public record AdminScholarshipDetailResponse(
		String scholarshipId,
		String title,
		@Schema(nullable = true) String organization,
		@Schema(nullable = true) String description,
		@Schema(nullable = true) OffsetDateTime applicationStartAt,
		@Schema(nullable = true) OffsetDateTime applicationEndAt,
		@Schema(nullable = true) String applicationPeriodText,
		String sourceUrl,
		List<Requirement> requirements,
		List<Document> documents,
		int version,
		OffsetDateTime updatedAt,
		String processingStatus,
		OffsetDateTime collectedAt,
		@Schema(nullable = true) ProcessingError processingError
) {
	public record Requirement(
			String conditionId,
			String field,
			String operator,
			@Schema(nullable = true) JsonNode expectedValue,
			String description,
			boolean required,
			@Schema(nullable = true) String sourceQuote
	) { }

	public record Document(String documentId, String fileName, String fileType) { }

	public record ProcessingError(String code, String message) { }
}
