package com.f5.scholarship_backend.domain.scholarship.controller.docs;

import com.f5.scholarship_backend.domain.scholarship.dto.ScholarshipDetailResponse;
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
}
