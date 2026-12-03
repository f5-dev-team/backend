package com.f5.scholarship_backend.domain.notification.controller.docs;

import java.security.Principal;
import com.f5.scholarship_backend.domain.notification.dto.NotificationListResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;

@Tag(name = "학생 알림")
@SecurityRequirement(name = "bearerAuth")
public interface NotificationControllerDocs {
	@Operation(operationId = "getMyNotifications", summary = "본인 알림 목록 조회",
			description = "로그인한 학생의 알림을 생성 시각과 알림 ID 내림차순으로 조회합니다.")
	@ApiResponse(responseCode = "200", description = "알림 목록 조회 성공", useReturnTypeSchema = true)
	ResponseEntity<com.f5.scholarship_backend.global.response.ApiResponse<NotificationListResponse>> getNotifications(
			@Parameter(description = "0부터 시작하는 페이지", example = "0") int page,
			@Parameter(description = "페이지 크기 (1~100)", example = "20") int size,
			@Parameter(hidden = true) Principal principal, @Parameter(hidden = true) HttpServletRequest request);
}
