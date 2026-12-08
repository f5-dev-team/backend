package com.f5.scholarship_backend.domain.scholarship.service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import com.f5.scholarship_backend.domain.scholarship.dto.UserBookmarkListResponse;
import com.f5.scholarship_backend.domain.scholarship.dto.UserBookmarkListResponse.BookmarkItem;
import com.f5.scholarship_backend.domain.scholarship.dto.UserHiddenScholarshipListResponse;
import com.f5.scholarship_backend.domain.scholarship.dto.UserHiddenScholarshipListResponse.HiddenScholarshipItem;
import com.f5.scholarship_backend.domain.scholarship.dto.UserScholarshipStateUpsertResponse;
import com.f5.scholarship_backend.domain.scholarship.entity.UserScholarshipStateEntity;
import com.f5.scholarship_backend.domain.scholarship.enums.UserScholarshipState;
import com.f5.scholarship_backend.domain.scholarship.repository.ScholarshipRepository;
import com.f5.scholarship_backend.domain.scholarship.repository.UserScholarshipStateRepository;
import com.f5.scholarship_backend.global.exception.BusinessException;
import com.f5.scholarship_backend.global.exception.ErrorCode;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static com.f5.scholarship_backend.domain.scholarship.service.ScholarshipDetailService.requireId;
import static com.f5.scholarship_backend.domain.scholarship.service.ScholarshipDetailService.utc;

@Service
public class UserScholarshipStateService {
	private static final ZoneId KOREA = ZoneId.of("Asia/Seoul");

	private final UserScholarshipStateRepository states;
	private final ScholarshipRepository scholarships;
	private final UserScholarshipStateWriteService writes;
	private final Clock clock;

	public UserScholarshipStateService(UserScholarshipStateRepository states, ScholarshipRepository scholarships,
			UserScholarshipStateWriteService writes, Clock clock) {
		this.states = states;
		this.scholarships = scholarships;
		this.writes = writes;
		this.clock = clock;
	}

	@Transactional(readOnly = true)
	public UserBookmarkListResponse findBookmarks(long userId, int page, int size) {
		validatePage(page, size);
		var rows = states.findByUserIdAndState(userId, UserScholarshipState.BOOKMARKED, PageRequest.of(page, size));
		List<BookmarkItem> items = rows.getContent().stream()
				.map(row -> new BookmarkItem(row.getScholarshipId().toString(), row.getTitle(), row.getPublishedDate(),
						utc(row.getApplicationStartAt()), utc(row.getApplicationEndAt()), row.getApplicationPeriodText(),
						dDay(row.getApplicationEndAt()), utc(row.getUpdatedAt())))
				.toList();
		return new UserBookmarkListResponse(items, page, size, rows.getTotalElements(), rows.getTotalPages());
	}

	@Transactional(readOnly = true)
	public UserHiddenScholarshipListResponse findHiddenScholarships(long userId, int page, int size) {
		validatePage(page, size);
		var rows = states.findByUserIdAndState(userId, UserScholarshipState.HIDDEN, PageRequest.of(page, size));
		List<HiddenScholarshipItem> items = rows.getContent().stream()
				.map(row -> new HiddenScholarshipItem(row.getScholarshipId().toString(), row.getTitle(), row.getPublishedDate(),
						utc(row.getApplicationStartAt()), utc(row.getApplicationEndAt()), row.getApplicationPeriodText(),
						dDay(row.getApplicationEndAt()), utc(row.getUpdatedAt())))
				.toList();
		return new UserHiddenScholarshipListResponse(items, page, size, rows.getTotalElements(), rows.getTotalPages());
	}

	public UserScholarshipStateUpsertResponse putBookmark(long userId, String scholarshipId) {
		return putState(userId, scholarshipId, UserScholarshipState.BOOKMARKED);
	}

	public UserScholarshipStateUpsertResponse putHiddenScholarship(long userId, String scholarshipId) {
		return putState(userId, scholarshipId, UserScholarshipState.HIDDEN);
	}

	public void deleteBookmark(long userId, String scholarshipId) {
		deleteState(userId, scholarshipId, UserScholarshipState.BOOKMARKED);
	}

	public void deleteHiddenScholarship(long userId, String scholarshipId) {
		deleteState(userId, scholarshipId, UserScholarshipState.HIDDEN);
	}

	private UserScholarshipStateUpsertResponse putState(long userId, String scholarshipId,
			UserScholarshipState requested) {
		long id = requireExistingScholarship(scholarshipId);
		try {
			return toResponse(writes.putState(userId, id, requested));
		} catch (DataIntegrityViolationException uniqueConflict) {
			UserScholarshipStateEntity current = writes.findState(userId, id)
					.orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));
			if (current.getState() != requested) {
				throw new BusinessException(ErrorCode.SCHOLARSHIP_STATE_CONFLICT);
			}
			return new UserScholarshipStateUpsertResponse(current.getScholarshipId().toString(),
					current.getState(), utc(current.getUpdatedAt()));
		}
	}

	private void deleteState(long userId, String scholarshipId, UserScholarshipState state) {
		long id = requireExistingScholarship(scholarshipId);
		writes.deleteState(userId, id, state);
	}

	private long requireExistingScholarship(String scholarshipId) {
		long id = requireId(scholarshipId);
		if (!scholarships.existsById(id)) {
			throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
		}
		return id;
	}

	private void validatePage(int page, int size) {
		if (page < 0 || size < 1 || size > 100) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR);
		}
	}

	private Long dDay(Instant applicationEndAt) {
		if (applicationEndAt == null) {
			return null;
		}
		LocalDate today = LocalDate.now(clock.withZone(KOREA));
		LocalDate endDate = applicationEndAt.atZone(KOREA).toLocalDate();
		return ChronoUnit.DAYS.between(today, endDate);
	}

	private UserScholarshipStateUpsertResponse toResponse(UserScholarshipStateWriteService.UpsertResult result) {
		return new UserScholarshipStateUpsertResponse(Long.toString(result.scholarshipId()),
				result.state(), utc(result.updatedAt()));
	}
}

