package com.f5.scholarship_backend.domain.scholarship.controller.docs;

import java.security.Principal;
import com.f5.scholarship_backend.domain.document.dto.DocumentAccessResponse;
import com.f5.scholarship_backend.domain.scholarship.dto.AdminScholarshipDetailResponse;
import com.f5.scholarship_backend.domain.scholarship.dto.AdminScholarshipListResponse;
import com.f5.scholarship_backend.domain.scholarship.dto.AdminScholarshipUpdateRequest;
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

@Tag(name = "관리자 장학 공고")
@SecurityRequirement(name = "bearerAuth")
public interface AdminScholarshipControllerDocs {
	@Operation(operationId = "getAdminScholarships", summary = "수집 장학 공고 목록 조회",
			description = "최신 버전의 공고를 최초 수집 시각과 ID 내림차순으로 조회합니다.")
	@ApiResponses({
			@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "목록 조회 성공",
					useReturnTypeSchema = true),
			@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "VALIDATION_ERROR",
					content = @Content(mediaType = "application/problem+json",
							schema = @Schema(ref = "#/components/schemas/ApiProblem")))
	})
	ResponseEntity<ApiResponse<AdminScholarshipListResponse>> getScholarships(
			@Parameter(description = "0부터 시작하는 페이지", example = "0") int page,
			@Parameter(description = "페이지 크기 (1~100)", example = "20") int size,
			@Parameter(description = "공고 제목 일부 또는 장학금 ID", example = "성적우수") String keyword,
			@Parameter(description = "문서 처리 상태", schema = @Schema(allowableValues = {
					"PENDING", "PROCESSING", "READY", "FAILED"})) String processingStatus,
			@Parameter(hidden = true) HttpServletRequest request);

	@Operation(operationId = "getAdminScholarship", summary = "수집 장학 공고 상세 조회",
			description = "최신 공고 버전의 자격조건, 원본 문서, 문서 처리 상태를 조회합니다.")
	@ApiResponses({
			@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "상세 조회 성공",
					useReturnTypeSchema = true),
			@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "RESOURCE_NOT_FOUND",
					content = @Content(mediaType = "application/problem+json",
							schema = @Schema(ref = "#/components/schemas/ApiProblem")))
	})
	ResponseEntity<ApiResponse<AdminScholarshipDetailResponse>> getScholarship(
			@Parameter(description = "장학금 ID", example = "1001") String scholarshipId,
			@Parameter(hidden = true) HttpServletRequest request);

	@Operation(operationId = "updateAdminScholarship", summary = "장학 공고 데이터 수정",
			description = "현재 버전으로 공고 정보나 자격조건을 정정합니다. 생략한 필드는 유지하며 실제 변경만 새 버전으로 저장합니다.")
	@ApiResponses({
			@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "수정 후 상세 정보",
					useReturnTypeSchema = true),
			@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "VALIDATION_ERROR",
					content = @Content(mediaType = "application/problem+json",
							schema = @Schema(ref = "#/components/schemas/ApiProblem"))),
			@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "RESOURCE_NOT_FOUND",
					content = @Content(mediaType = "application/problem+json",
							schema = @Schema(ref = "#/components/schemas/ApiProblem"))),
			@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "VERSION_CONFLICT",
					content = @Content(mediaType = "application/problem+json",
							schema = @Schema(ref = "#/components/schemas/ApiProblem")))
	})
	ResponseEntity<ApiResponse<AdminScholarshipDetailResponse>> updateScholarship(
			@Parameter(description = "장학금 ID", example = "1001") String scholarshipId,
			AdminScholarshipUpdateRequest patch, @Parameter(hidden = true) Principal principal,
			@Parameter(hidden = true) HttpServletRequest request);

	@Operation(operationId = "getAdminScholarshipDocument", summary = "장학 공고 원본 접근 정보 조회",
			description = "해당 공고에 연결된 원본의 유효기간이 있는 접근 URL을 반환합니다.")
	@ApiResponses({
			@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "원본 접근 정보",
					useReturnTypeSchema = true),
			@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "RESOURCE_NOT_FOUND",
					content = @Content(mediaType = "application/problem+json",
							schema = @Schema(ref = "#/components/schemas/ApiProblem"))),
			@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "503", description = "SERVICE_UNAVAILABLE",
					content = @Content(mediaType = "application/problem+json",
							schema = @Schema(ref = "#/components/schemas/ApiProblem")))
	})
	ResponseEntity<ApiResponse<DocumentAccessResponse>> getScholarshipDocument(
			@Parameter(description = "장학금 ID", example = "1001") String scholarshipId,
			@Parameter(description = "해당 장학금에 연결된 문서 ID", example = "2001") String documentId,
			@Parameter(hidden = true) HttpServletRequest request);
}
