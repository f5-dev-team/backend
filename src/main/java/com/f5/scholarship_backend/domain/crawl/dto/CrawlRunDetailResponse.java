package com.f5.scholarship_backend.domain.crawl.dto;

import java.time.OffsetDateTime;
import java.util.List;
import com.f5.scholarship_backend.domain.crawl.enums.CrawlRunStatus;
import io.swagger.v3.oas.annotations.media.Schema;

public record CrawlRunDetailResponse(
		String crawlRunId,
		@Schema(description = "크롤링 실행 로그 추적 ID") String requestId,
		CrawlRunStatus status,
		OffsetDateTime startedAt,
		@Schema(nullable = true) OffsetDateTime finishedAt,
		int discoveredCount,
		int collectedCount,
		int skippedCount,
		int failedCount,
		String sourceUrl,
		List<ErrorSummary> errors,
		long errorCount,
		boolean errorsTruncated
) {
	public record ErrorSummary(
			String code,
			String message,
			@Schema(nullable = true) String sourceUrl,
			OffsetDateTime occurredAt,
			String requestId
	) { }
}
