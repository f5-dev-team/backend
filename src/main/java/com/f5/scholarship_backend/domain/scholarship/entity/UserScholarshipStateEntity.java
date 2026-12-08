package com.f5.scholarship_backend.domain.scholarship.entity;

import java.time.Instant;
import com.f5.scholarship_backend.domain.scholarship.enums.UserScholarshipState;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "user_scholarship_states", uniqueConstraints = @UniqueConstraint(
		name = "uk_user_scholarship_states_user_scholarship", columnNames = {"user_id", "scholarship_id"}),
		indexes = @Index(name = "ix_user_scholarship_states_user_state",
				columnList = "user_id, state, updated_at, scholarship_id"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class UserScholarshipStateEntity {
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "user_scholarship_state_id")
	private Long id;

	@Column(name = "user_id", nullable = false)
	private Long userId;

	@Column(name = "scholarship_id", nullable = false)
	private Long scholarshipId;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private UserScholarshipState state;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	public UserScholarshipStateEntity(long userId, long scholarshipId, UserScholarshipState state, Instant now) {
		this.userId = userId;
		this.scholarshipId = scholarshipId;
		this.state = state;
		this.createdAt = now;
		this.updatedAt = now;
	}
}

