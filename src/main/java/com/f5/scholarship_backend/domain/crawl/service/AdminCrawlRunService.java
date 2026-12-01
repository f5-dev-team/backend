package com.f5.scholarship_backend.domain.crawl.service;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import com.f5.scholarship_backend.domain.crawl.dto.CrawlRunDetailResponse;
import com.f5.scholarship_backend.domain.crawl.dto.CrawlRunDetailResponse.ErrorSummary;
import com.f5.scholarship_backend.domain.crawl.dto.CrawlRunListResponse;
import com.f5.scholarship_backend.domain.crawl.dto.CrawlRunListResponse.Item;
import com.f5.scholarship_backend.domain.crawl.entity.CrawlRun;
import com.f5.scholarship_backend.domain.crawl.enums.CrawlRunStatus;
import com.f5.scholarship_backend.domain.crawl.repository.CrawlErrorRepository;
import com.f5.scholarship_backend.domain.crawl.repository.CrawlRunRepository;
import com.f5.scholarship_backend.global.exception.BusinessException;
import com.f5.scholarship_backend.global.exception.ErrorCode;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class AdminCrawlRunService {
	private static final Sort LATEST_FIRST = Sort.by(Sort.Direction.DESC, "startedAt", "id");
	private final CrawlRunRepository runs;
	private final CrawlErrorRepository errors;

	public AdminCrawlRunService(CrawlRunRepository runs, CrawlErrorRepository errors) {
		this.runs = runs;
		this.errors = errors;
	}

	public CrawlRunListResponse findRuns(int page, int size, CrawlRunStatus status) {
		if (page < 0 || size < 1 || size > 100) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR);
		}
		long total = status == null ? runs.count() : runs.countByStatus(status.name());
		long totalPages = total == 0 ? 0 : (total - 1) / size + 1;
		if (page >= totalPages) {
			return new CrawlRunListResponse(List.of(), page, size, total, totalPages);
		}
		var pageable = PageRequest.of(page, size, LATEST_FIRST);
		var rows = status == null ? runs.findAllBy(pageable) : runs.findByStatus(status.name(), pageable);
		var items = rows.stream().map(AdminCrawlRunService::toItem).toList();
		return new CrawlRunListResponse(items, page, size, total, totalPages);
	}

	public CrawlRunDetailResponse findRun(String crawlRunId) {
		long id = requireId(crawlRunId);
		var run = runs.findById(id).orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));
		long errorCount = errors.countByRunId(id);
		var summaries = errors.findTop100ByRunIdOrderByOccurredAtAscIdAsc(id).stream()
				.map(error -> new ErrorSummary(error.getCode(), error.getMessage(), error.getSourceUrl(),
						utc(error.getOccurredAt()), run.getRequestId()))
				.toList();
		var item = toItem(run);
		return new CrawlRunDetailResponse(item.crawlRunId(), item.requestId(), item.status(), item.startedAt(), item.finishedAt(),
				item.discoveredCount(), item.collectedCount(), item.skippedCount(), item.failedCount(), run.getSourceUrl(),
				summaries, errorCount, errorCount > summaries.size());
	}

	private static Item toItem(CrawlRun run) {
		return new Item(run.getId().toString(), run.getRequestId(), CrawlRunStatus.valueOf(run.getStatus()), utc(run.getStartedAt()),
				utc(run.getFinishedAt()), run.getDiscoveredCount(), run.getCollectedCount(), run.getSkippedCount(),
				run.getFailedCount());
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
