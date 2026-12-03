package com.f5.scholarship_backend.domain.notification.repository;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import com.f5.scholarship_backend.domain.notification.enums.NotificationType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class NotificationWriter {
	private static final String ELIGIBLE_EVENT = "concat('eligible:', a.analysis_id, ':', i.scholarship_id)";
	private final JdbcTemplate jdbc;

	public NotificationWriter(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	public void insertForSubscribers(long scholarshipId, NotificationType type, String event, String message, Instant time) {
		jdbc.update("""
				insert into notifications (user_id, scholarship_id, analysis_id, type, message, event_key, created_at)
				select u.user_id, ?, null, ?, ?, ?, ?
				from users u left join notifications n on n.user_id = u.user_id and n.event_key = ?
				where u.role = 'USER' and u.notification_agreed = 1 and n.notification_id is null
				""", scholarshipId, type.name(), message, event, LocalDateTime.ofInstant(time, ZoneOffset.UTC), event);
	}

	public void insertForCompletedAnalysis(long analysisId, Instant time) {
		jdbc.update("""
				insert into notifications (user_id, scholarship_id, analysis_id, type, message, event_key, created_at)
				select a.user_id, i.scholarship_id, a.analysis_id, 'ELIGIBLE_SCHOLARSHIP',
				       concat(v.title, ' 자격조건을 충족했습니다.'), %1$s, ?
				from analyses a join users u on u.user_id = a.user_id
				join analysis_items i on i.analysis_id = a.analysis_id
				join scholarship_versions v on v.scholarship_id = i.scholarship_id and v.version = i.scholarship_version
				left join notifications n on n.user_id = a.user_id and n.event_key = %1$s
				where a.analysis_id = ? and a.status = 'COMPLETED' and u.role = 'USER' and u.notification_agreed = 1
				  and i.eligibility_status = 'ELIGIBLE' and i.exclusion_reason is null
				  and i.result_completed_at is not null and n.notification_id is null
				""".formatted(ELIGIBLE_EVENT), LocalDateTime.ofInstant(time, ZoneOffset.UTC), analysisId);
	}
}
