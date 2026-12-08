package com.f5.scholarship_backend.domain.student.controller.docs;

import java.security.Principal;
import com.f5.scholarship_backend.domain.student.dto.StudentProfileSaveRequest;
import com.f5.scholarship_backend.domain.student.dto.StudentProfileResponse;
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

@Tag(name = "학생 정보", description = "본인의 학생 정보 관리")
public interface StudentProfileControllerDocs {
	/** 학생 정보 전체 저장 API의 요청·응답 및 인증 요구를 문서화한다. */
	@Operation(operationId = "saveStudentProfile", summary = "학생 정보 저장·전체 교체",
			description = "nationalityType 외의 최상위 키는 모두 전달하며 미입력 값은 null입니다. "
					+ "nationalityType 생략 시 기존 값을 유지하고 명시적 null이면 지웁니다. 최초 저장은 201, 교체는 200입니다. "
					+ "동일 값 재저장 시 버전과 갱신 시각을 유지합니다.")
	@SecurityRequirement(name = "bearerAuth")
	@ApiResponses({
			@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "기존 정보 교체", useReturnTypeSchema = true),
			@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "201", description = "최초 저장", useReturnTypeSchema = true),
			@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "요청 형식 또는 입력값 오류",
					content = @Content(mediaType = "application/problem+json",
							schema = @Schema(ref = "#/components/schemas/ApiProblem"))),
			@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "인증 정보가 없거나 유효하지 않음",
					content = @Content(mediaType = "application/problem+json",
							schema = @Schema(ref = "#/components/schemas/ApiProblem"))),
			@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "학생 권한 없음",
					content = @Content(mediaType = "application/problem+json",
							schema = @Schema(ref = "#/components/schemas/ApiProblem"))),
			@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "VERSION_CONFLICT: 동시 저장 충돌",
					content = @Content(mediaType = "application/problem+json",
							schema = @Schema(ref = "#/components/schemas/ApiProblem")))
	})
	ResponseEntity<ApiResponse<StudentProfileResponse>> saveStudentProfile(
			StudentProfileSaveRequest request, @Parameter(hidden = true) Principal principal,
			@Parameter(hidden = true) HttpServletRequest servletRequest);

	@Operation(operationId = "getStudentProfile", summary = "본인 학생 정보 조회",
			description = "프로필이 없으면 404를 반환하며, 응답에는 Cache-Control: no-store를 적용합니다.")
	@SecurityRequirement(name = "bearerAuth")
	@ApiResponses({
			@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", useReturnTypeSchema = true),
			@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "요청 형식 오류",
					content = @Content(mediaType = "application/problem+json",
							schema = @Schema(ref = "#/components/schemas/ApiProblem"))),
			@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "인증 정보가 없거나 유효하지 않음",
					content = @Content(mediaType = "application/problem+json",
							schema = @Schema(ref = "#/components/schemas/ApiProblem"))),
			@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "학생 권한 없음",
					content = @Content(mediaType = "application/problem+json",
							schema = @Schema(ref = "#/components/schemas/ApiProblem"))),
			@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "RESOURCE_NOT_FOUND: 프로필 미등록",
					content = @Content(mediaType = "application/problem+json",
							schema = @Schema(ref = "#/components/schemas/ApiProblem")))
	})
	ResponseEntity<ApiResponse<StudentProfileResponse>> getStudentProfile(
			@Parameter(hidden = true) Principal principal, @Parameter(hidden = true) HttpServletRequest servletRequest);
}
