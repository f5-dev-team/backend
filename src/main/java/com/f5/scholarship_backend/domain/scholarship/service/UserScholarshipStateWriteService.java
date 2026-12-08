package com.f5.scholarship_backend.domain.scholarship.service;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import com.f5.scholarship_backend.domain.scholarship.entity.UserScholarshipStateEntity;
import com.f5.scholarship_backend.domain.scholarship.enums.UserScholarshipState;
import com.f5.scholarship_backend.domain.scholarship.repository.UserScholarshipStateRepository;
import com.f5.scholarship_backend.global.exception.BusinessException;
import com.f5.scholarship_backend.global.exception.ErrorCode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserScholarshipStateWriteService {
	private final UserScholarshipStateRepository states;
	private final Clock clock;

	public UserScholarshipStateWriteService(UserScholarshipStateRepository states, Clock clock) {
		this.states = states;
		this.clock = clock;
	}

	@Transactional
	public UpsertResult putState(long userId, long scholarshipId, UserScholarshipState requested) {
		Optional<UserScholarshipStateEntity> current = states.findByUserIdAndScholarshipId(userId, scholarshipId);
		if (current.isEmpty()) {
			Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
			var created = states.saveAndFlush(new UserScholarshipStateEntity(userId, scholarshipId, requested, now));
			return new UpsertResult(created.getScholarshipId(), created.getState(), created.getUpdatedAt());
		}
		var saved = current.orElseThrow();
		if (saved.getState() != requested) {
			throw new BusinessException(ErrorCode.SCHOLARSHIP_STATE_CONFLICT);
		}
		return new UpsertResult(saved.getScholarshipId(), saved.getState(), saved.getUpdatedAt());
	}

	@Transactional
	public void deleteState(long userId, long scholarshipId, UserScholarshipState state) {
		int deleted = states.deleteByUserIdAndScholarshipIdAndState(userId, scholarshipId, state);
		if (deleted == 0) {
			throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
		}
	}

	@Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW)
	public Optional<UserScholarshipStateEntity> findState(long userId, long scholarshipId) {
		return states.findByUserIdAndScholarshipId(userId, scholarshipId);
	}

	public record UpsertResult(long scholarshipId, UserScholarshipState state, Instant updatedAt) {
	}
}

