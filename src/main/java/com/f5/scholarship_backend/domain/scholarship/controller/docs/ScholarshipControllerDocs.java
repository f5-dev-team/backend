package com.f5.scholarship_backend.domain.scholarship.controller.docs;

import com.f5.scholarship_backend.domain.scholarship.dto.ScholarshipDetailResponse;
import com.f5.scholarship_backend.domain.scholarship.dto.ScholarshipNoticeListResponse;
import com.f5.scholarship_backend.domain.scholarship.entity.ScholarshipNoticeType;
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

@Tag(name = "장학 공고")
@SecurityRequirement(name = "bearerAuth")
public interface ScholarshipControllerDocs {
	@Operation(operationId = "getScholarship", summary = "장학 공고 단건 조회",
			description = "최신 공고 버전의 기본 정보, 신청 기간, 자격조건과 원본 문서 정보를 조회합니다.")
	@ApiResponses({
			@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "상세 조회 성공",
					useReturnTypeSchema = true),
			@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "RESOURCE_NOT_FOUND",
					content = @Content(mediaType = "application/problem+json",
							schema = @Schema(ref = "#/components/schemas/ApiProblem")))
	})
	ResponseEntity<ApiResponse<ScholarshipDetailResponse>> getScholarship(
			@Parameter(description = "장학금 ID", example = "1001") String scholarshipId,
			@Parameter(hidden = true) HttpServletRequest request);
	@Operation(operationId = "getScholarshipNotices", summary = "결과 안내·기타 공고 목록 조회",
			description = "학생 분석 없이 조회하며, 게시일 기준 최신순으로 정렬하고 본인이 숨긴 공고는 제외합니다.")
	@ApiResponses({
			@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "목록 조회 성공",
					useReturnTypeSchema = true),
			@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "VALIDATION_ERROR",
					content = @Content(mediaType = "application/problem+json",
							schema = @Schema(ref = "#/components/schemas/ApiProblem"))),
			@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "TOKEN_INVALID",
					content = @Content(mediaType = "application/problem+json",
							schema = @Schema(ref = "#/components/schemas/ApiProblem")))
	})
	ResponseEntity<ApiResponse<ScholarshipNoticeListResponse>> getScholarshipNotices(
			@Parameter(description = "공고 유형", schema = @Schema(allowableValues = {"RESULT", "OTHER"})) ScholarshipNoticeType noticeType,
			@Parameter(description = "페이지 번호", example = "0") int page,
			@Parameter(description = "페이지 크기", example = "20") int size,
			@Parameter(hidden = true) String userId,
			@Parameter(hidden = true) HttpServletRequest request);
}
