package com.f5.scholarship_backend.domain.crawl.controller.docs;

import com.f5.scholarship_backend.domain.crawl.dto.CrawlRunDetailResponse;
import com.f5.scholarship_backend.domain.crawl.dto.CrawlRunListResponse;
import com.f5.scholarship_backend.domain.crawl.enums.CrawlRunStatus;
import com.f5.scholarship_backend.global.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;

@Tag(name = "관리자 크롤링")
@SecurityRequirement(name = "bearerAuth")
public interface AdminCrawlRunControllerDocs {
	@Operation(operationId = "getCrawlRuns", summary = "크롤링 실행 이력 조회",
			description = "크롤링 실행과 실행별 집계를 시작 시각과 실행 ID 내림차순으로 조회합니다.")
	@ApiResponses({
			@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "실행 이력 조회 성공",
					useReturnTypeSchema = true),
			@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "VALIDATION_ERROR",
					content = @Content(mediaType = "application/problem+json",
							schema = @Schema(ref = "#/components/schemas/ApiProblem")))
	})
	ResponseEntity<ApiResponse<CrawlRunListResponse>> getCrawlRuns(
			@Parameter(description = "0부터 시작하는 페이지", example = "0") int page,
			@Parameter(description = "페이지 크기 (1~100)", example = "20") int size,
			@Parameter(description = "크롤링 실행 상태") CrawlRunStatus status,
			@Parameter(hidden = true) HttpServletRequest request);

	@Operation(operationId = "getCrawlRun", summary = "크롤링 실행 상세 조회",
			description = "실행 상태와 집계, 발생 시각순 오류 요약 최대 100건 및 로그 추적 ID를 조회합니다.")
	@ApiResponses({
			@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "실행 상세 조회 성공",
					useReturnTypeSchema = true),
			@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "RESOURCE_NOT_FOUND",
					content = @Content(mediaType = "application/problem+json",
							schema = @Schema(ref = "#/components/schemas/ApiProblem")))
	})
	ResponseEntity<ApiResponse<CrawlRunDetailResponse>> getCrawlRun(
			@Parameter(description = "크롤링 실행 ID", example = "7001") String crawlRunId,
			@Parameter(hidden = true) HttpServletRequest request);
}
