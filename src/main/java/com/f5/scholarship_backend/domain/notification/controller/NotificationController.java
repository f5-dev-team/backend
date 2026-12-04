package com.f5.scholarship_backend.domain.notification.controller;

import java.security.Principal;
import com.f5.scholarship_backend.domain.notification.controller.docs.NotificationControllerDocs;
import com.f5.scholarship_backend.domain.notification.dto.NotificationListResponse;
import com.f5.scholarship_backend.domain.notification.service.NotificationService;
import com.f5.scholarship_backend.global.config.RequestIdFilter;
import com.f5.scholarship_backend.global.response.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/users/me/notifications")
public class NotificationController implements NotificationControllerDocs {
	private final NotificationService notifications;

	public NotificationController(NotificationService notifications) {
		this.notifications = notifications;
	}

	@Override
	@GetMapping
	public ResponseEntity<ApiResponse<NotificationListResponse>> getNotifications(
			@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size,
			Principal principal, HttpServletRequest request) {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.of(
				notifications.findForUser(principal == null ? null : principal.getName(), page, size),
				RequestIdFilter.getRequestId(request)));
	}
}
