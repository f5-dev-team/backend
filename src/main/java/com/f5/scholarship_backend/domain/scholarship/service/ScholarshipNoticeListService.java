package com.f5.scholarship_backend.domain.scholarship.service;

import java.util.List;
import com.f5.scholarship_backend.domain.scholarship.dto.ScholarshipNoticeListResponse;
import com.f5.scholarship_backend.domain.scholarship.dto.ScholarshipNoticeListResponse.Notice;
import com.f5.scholarship_backend.domain.scholarship.entity.ScholarshipNoticeType;
import com.f5.scholarship_backend.domain.scholarship.enums.UserScholarshipState;
import com.f5.scholarship_backend.domain.scholarship.repository.ScholarshipNoticeClassificationRepository;
import com.f5.scholarship_backend.global.exception.BusinessException;
import com.f5.scholarship_backend.global.exception.ErrorCode;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ScholarshipNoticeListService {
	private final ScholarshipNoticeClassificationRepository classifications;

	public ScholarshipNoticeListService(ScholarshipNoticeClassificationRepository classifications) {
		this.classifications = classifications;
	}

	@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
	public ScholarshipNoticeListResponse findNotices(long userId, ScholarshipNoticeType noticeType, int page, int size) {
		if (page < 0 || size < 1 || size > 100
				|| (noticeType != ScholarshipNoticeType.RESULT && noticeType != ScholarshipNoticeType.OTHER)) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR);
		}
		long total = classifications.countLatestNotices(noticeType, userId, UserScholarshipState.HIDDEN);
		int totalPages = Math.toIntExact(total == 0 ? 0 : (total - 1) / size + 1);
		if (page >= totalPages) {
			return new ScholarshipNoticeListResponse(List.of(), page, size, total, totalPages);
		}
		var result = classifications.findLatestNotices(noticeType, userId, UserScholarshipState.HIDDEN,
				PageRequest.of(page, size));
		var notices = result.stream().map(row -> new Notice(Long.toString(row.getScholarshipId()),
				row.getScholarshipVersion(), row.getTitle(), noticeType, row.getPublishedDate(), row.getSourceUrl())).toList();
		return new ScholarshipNoticeListResponse(notices, page, size, total, totalPages);
	}
}
