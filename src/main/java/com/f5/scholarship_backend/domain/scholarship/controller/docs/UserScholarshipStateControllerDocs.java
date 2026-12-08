package com.f5.scholarship_backend.domain.scholarship.controller.docs;

import java.security.Principal;
import com.f5.scholarship_backend.domain.scholarship.dto.UserBookmarkListResponse;
import com.f5.scholarship_backend.domain.scholarship.dto.UserHiddenScholarshipListResponse;
import com.f5.scholarship_backend.domain.scholarship.dto.UserScholarshipStateUpsertResponse;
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

@Tag(name = "내 장학 공고 상태")
public interface UserScholarshipStateControllerDocs {
	@Operation(operationId = "getMyBookmarks", summary = "내 북마크 장학 공고 목록 조회")
	@SecurityRequirement(name = "bearerAuth")
	@ApiResponses({
			@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "조회 성공",
					useReturnTypeSchema = true),
			@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "VALIDATION_ERROR",
					content = @Content(mediaType = "application/problem+json",
							schema = @Schema(ref = "#/components/schemas/ApiProblem")))
	})
	ResponseEntity<ApiResponse<UserBookmarkListResponse>> getMyBookmarks(
			@Parameter(description = "0부터 시작하는 페이지", example = "0") int page,
			@Parameter(description = "페이지 크기 (1~100)", example = "20") int size,
			@Parameter(hidden = true) Principal principal,
			@Parameter(hidden = true) HttpServletRequest request);

	@Operation(operationId = "putMyBookmark", summary = "내 북마크 등록")
	@SecurityRequirement(name = "bearerAuth")
	@ApiResponses({
			@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "등록 성공",
					useReturnTypeSchema = true),
			@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "RESOURCE_NOT_FOUND",
					content = @Content(mediaType = "application/problem+json",
							schema = @Schema(ref = "#/components/schemas/ApiProblem"))),
			@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "SCHOLARSHIP_STATE_CONFLICT",
					content = @Content(mediaType = "application/problem+json",
							schema = @Schema(ref = "#/components/schemas/ApiProblem")))
	})
	ResponseEntity<ApiResponse<UserScholarshipStateUpsertResponse>> putMyBookmark(
			@Parameter(description = "장학금 ID", example = "1001") String scholarshipId,
			@Parameter(hidden = true) Principal principal,
			@Parameter(hidden = true) HttpServletRequest request);

	@Operation(operationId = "deleteMyBookmark", summary = "내 북마크 해제")
	@SecurityRequirement(name = "bearerAuth")
	@ApiResponses({
			@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "해제 성공",
					useReturnTypeSchema = true),
			@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "RESOURCE_NOT_FOUND",
					content = @Content(mediaType = "application/problem+json",
							schema = @Schema(ref = "#/components/schemas/ApiProblem")))
	})
	ResponseEntity<ApiResponse<Void>> deleteMyBookmark(
			@Parameter(description = "장학금 ID", example = "1001") String scholarshipId,
			@Parameter(hidden = true) Principal principal,
			@Parameter(hidden = true) HttpServletRequest request);

	@Operation(operationId = "getMyHiddenScholarships", summary = "내 숨김 장학 공고 목록 조회")
	@SecurityRequirement(name = "bearerAuth")
	@ApiResponses({
			@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "조회 성공",
					useReturnTypeSchema = true),
			@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "VALIDATION_ERROR",
					content = @Content(mediaType = "application/problem+json",
							schema = @Schema(ref = "#/components/schemas/ApiProblem")))
	})
	ResponseEntity<ApiResponse<UserHiddenScholarshipListResponse>> getMyHiddenScholarships(
			@Parameter(description = "0부터 시작하는 페이지", example = "0") int page,
			@Parameter(description = "페이지 크기 (1~100)", example = "20") int size,
			@Parameter(hidden = true) Principal principal,
			@Parameter(hidden = true) HttpServletRequest request);

	@Operation(operationId = "putMyHiddenScholarship", summary = "내 숨김 장학 공고 등록")
	@SecurityRequirement(name = "bearerAuth")
	@ApiResponses({
			@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "등록 성공",
					useReturnTypeSchema = true),
			@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "RESOURCE_NOT_FOUND",
					content = @Content(mediaType = "application/problem+json",
							schema = @Schema(ref = "#/components/schemas/ApiProblem"))),
			@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "SCHOLARSHIP_STATE_CONFLICT",
					content = @Content(mediaType = "application/problem+json",
							schema = @Schema(ref = "#/components/schemas/ApiProblem")))
	})
	ResponseEntity<ApiResponse<UserScholarshipStateUpsertResponse>> putMyHiddenScholarship(
			@Parameter(description = "장학금 ID", example = "1001") String scholarshipId,
			@Parameter(hidden = true) Principal principal,
			@Parameter(hidden = true) HttpServletRequest request);

	@Operation(operationId = "deleteMyHiddenScholarship", summary = "내 숨김 장학 공고 복구")
	@SecurityRequirement(name = "bearerAuth")
	@ApiResponses({
			@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "복구 성공",
					useReturnTypeSchema = true),
			@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "RESOURCE_NOT_FOUND",
					content = @Content(mediaType = "application/problem+json",
							schema = @Schema(ref = "#/components/schemas/ApiProblem")))
	})
	ResponseEntity<ApiResponse<Void>> deleteMyHiddenScholarship(
			@Parameter(description = "장학금 ID", example = "1001") String scholarshipId,
			@Parameter(hidden = true) Principal principal,
			@Parameter(hidden = true) HttpServletRequest request);
}

