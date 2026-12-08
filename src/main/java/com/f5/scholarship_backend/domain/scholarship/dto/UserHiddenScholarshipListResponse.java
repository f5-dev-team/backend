package com.f5.scholarship_backend.domain.scholarship.dto;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import io.swagger.v3.oas.annotations.media.Schema;

public record UserHiddenScholarshipListResponse(List<HiddenScholarshipItem> items, int page, int size,
		long totalElements, long totalPages) {
	public record HiddenScholarshipItem(
			String scholarshipId,
			String title,
			@Schema(nullable = true) LocalDate publishedDate,
			@Schema(nullable = true) OffsetDateTime applicationStartAt,
			@Schema(nullable = true) OffsetDateTime applicationEndAt,
			@Schema(nullable = true) String applicationPeriodText,
			@Schema(nullable = true) Long dDay,
			OffsetDateTime hiddenAt
	) { }
}

