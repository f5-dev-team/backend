package com.f5.scholarship_backend.domain.crawl.dto;

import java.time.OffsetDateTime;
import java.util.List;
import com.f5.scholarship_backend.domain.crawl.enums.CrawlRunStatus;
import io.swagger.v3.oas.annotations.media.Schema;

public record CrawlRunListResponse(List<Item> items, int page, int size, long totalElements, long totalPages) {
	public record Item(
			String crawlRunId,
			@Schema(description = "크롤링 실행 로그 추적 ID") String requestId,
			CrawlRunStatus status,
			OffsetDateTime startedAt,
			@Schema(nullable = true) OffsetDateTime finishedAt,
			int discoveredCount,
			int collectedCount,
			int skippedCount,
			int failedCount
	) { }
}
