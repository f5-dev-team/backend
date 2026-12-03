package com.f5.scholarship_backend.domain.notification.service;

import java.time.ZoneOffset;
import java.util.List;
import com.f5.scholarship_backend.domain.notification.dto.NotificationListResponse;
import com.f5.scholarship_backend.domain.notification.dto.NotificationListResponse.Item;
import com.f5.scholarship_backend.domain.notification.repository.NotificationRepository;
import com.f5.scholarship_backend.global.exception.BusinessException;
import com.f5.scholarship_backend.global.exception.ErrorCode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class NotificationService {
	private final NotificationRepository notifications;

	public NotificationService(NotificationRepository notifications) {
		this.notifications = notifications;
	}

	public NotificationListResponse findForUser(String userId, int page, int size) {
		long accountId = requireUserId(userId);
		if (page < 0 || size < 1 || size > 100) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR);
		}
		long total = notifications.countByUserId(accountId);
		long totalPages = total == 0 ? 0 : (total - 1) / size + 1;
		List<Item> items = page >= totalPages ? List.of()
				: notifications.findForUser(accountId, size, (long) page * size).stream()
						.map(row -> new Item(row.getId().toString(), row.getType(), row.getMessage(),
								row.getScholarshipId().toString(), row.getAnalysisId() == null ? null : row.getAnalysisId().toString(),
								row.getCreatedAt().atOffset(ZoneOffset.UTC)))
						.toList();
		return new NotificationListResponse(items, page, size, total, totalPages);
	}

	private static long requireUserId(String userId) {
		try {
			long id = Long.parseLong(userId);
			if (id > 0) {
				return id;
			}
		} catch (NumberFormatException invalid) {
			throw new BusinessException(ErrorCode.TOKEN_INVALID);
		}
		throw new BusinessException(ErrorCode.TOKEN_INVALID);
	}
}
