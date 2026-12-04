package com.f5.scholarship_backend.domain.crawl.controller;

import com.f5.scholarship_backend.domain.crawl.controller.docs.AdminCrawlRunControllerDocs;
import com.f5.scholarship_backend.domain.crawl.dto.CrawlRunDetailResponse;
import com.f5.scholarship_backend.domain.crawl.dto.CrawlRunListResponse;
import com.f5.scholarship_backend.domain.crawl.enums.CrawlRunStatus;
import com.f5.scholarship_backend.domain.crawl.service.AdminCrawlRunService;
import com.f5.scholarship_backend.global.config.RequestIdFilter;
import com.f5.scholarship_backend.global.response.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/crawl-runs")
public class AdminCrawlRunController implements AdminCrawlRunControllerDocs {
	private final AdminCrawlRunService service;

	public AdminCrawlRunController(AdminCrawlRunService service) {
		this.service = service;
	}

	@Override
	@GetMapping
	public ResponseEntity<ApiResponse<CrawlRunListResponse>> getCrawlRuns(
			@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size,
			@RequestParam(required = false) CrawlRunStatus status, HttpServletRequest request) {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.of(
				service.findRuns(page, size, status), RequestIdFilter.getRequestId(request)));
	}

	@Override
	@GetMapping("/{crawlRunId}")
	public ResponseEntity<ApiResponse<CrawlRunDetailResponse>> getCrawlRun(
			@PathVariable String crawlRunId, HttpServletRequest request) {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.of(
				service.findRun(crawlRunId), RequestIdFilter.getRequestId(request)));
	}
}
