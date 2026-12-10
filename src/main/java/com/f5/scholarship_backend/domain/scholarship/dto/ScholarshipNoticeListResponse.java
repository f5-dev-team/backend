package com.f5.scholarship_backend.domain.scholarship.dto;

import java.time.LocalDate;
import java.util.List;
import com.f5.scholarship_backend.domain.scholarship.entity.ScholarshipNoticeType;

public record ScholarshipNoticeListResponse(
		List<Notice> items, int page, int size, long totalElements, int totalPages) {

	public record Notice(String scholarshipId, int scholarshipVersion, String title,
			ScholarshipNoticeType noticeType, LocalDate publishedDate, String sourceUrl) { }
}
