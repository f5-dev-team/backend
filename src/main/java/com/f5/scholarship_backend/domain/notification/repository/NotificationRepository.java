package com.f5.scholarship_backend.domain.notification.repository;

import java.util.List;
import com.f5.scholarship_backend.domain.notification.entity.Notification;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

public interface NotificationRepository extends Repository<Notification, Long> {
	long countByUserId(long userId);

	@Query(value = """
			select * from notifications
			where user_id = :userId
			order by created_at desc, notification_id desc
			limit :size offset :offset
			""", nativeQuery = true)
	List<Notification> findForUser(long userId, int size, long offset);
}
