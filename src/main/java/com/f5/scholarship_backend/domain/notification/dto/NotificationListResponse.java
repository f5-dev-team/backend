package com.f5.scholarship_backend.domain.notification.dto;

import java.time.OffsetDateTime;
import java.util.List;
import com.f5.scholarship_backend.domain.notification.enums.NotificationType;
import io.swagger.v3.oas.annotations.media.Schema;

public record NotificationListResponse(List<Item> items, int page, int size, long totalElements, long totalPages) {
	public record Item(String notificationId, NotificationType type, String message, String scholarshipId,
			@Schema(nullable = true) String analysisId, OffsetDateTime createdAt) { }
}
