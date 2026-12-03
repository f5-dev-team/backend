package com.f5.scholarship_backend.domain.notification.entity;

import java.time.Instant;
import com.f5.scholarship_backend.domain.notification.enums.NotificationType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "notifications", uniqueConstraints = @UniqueConstraint(
		name = "uk_11_01", columnNames = {"user_id", "event_key"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Notification {
	@Id @GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "notification_id") private Long id;
	@Column(name = "user_id", nullable = false) private Long userId;
	@Column(name = "scholarship_id", nullable = false) private Long scholarshipId;
	@Column(name = "analysis_id") private Long analysisId;
	@Enumerated(EnumType.STRING) @JdbcTypeCode(SqlTypes.VARCHAR)
	@Column(nullable = false, length = 32) private NotificationType type;
	@Column(nullable = false, columnDefinition = "TEXT") private String message;
	@Column(name = "event_key", nullable = false, length = 191) private String eventKey;
	@Column(name = "created_at", nullable = false) private Instant createdAt;
}
