package com.f5.scholarship_backend.domain.scholarship.controller;

import com.f5.scholarship_backend.domain.scholarship.controller.docs.ScholarshipControllerDocs;
import com.f5.scholarship_backend.domain.scholarship.dto.ScholarshipDetailResponse;
import com.f5.scholarship_backend.domain.scholarship.service.ScholarshipDetailService;
import com.f5.scholarship_backend.domain.scholarship.dto.ScholarshipNoticeListResponse;
import com.f5.scholarship_backend.domain.scholarship.entity.ScholarshipNoticeType;
import com.f5.scholarship_backend.domain.scholarship.service.ScholarshipNoticeListService;
import com.f5.scholarship_backend.global.exception.BusinessException;
import com.f5.scholarship_backend.global.exception.ErrorCode;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import com.f5.scholarship_backend.global.config.RequestIdFilter;
import com.f5.scholarship_backend.global.response.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class ScholarshipController implements ScholarshipControllerDocs {
	private final ScholarshipDetailService scholarships;
	private final ScholarshipNoticeListService notices;

	public ScholarshipController(ScholarshipDetailService scholarships, ScholarshipNoticeListService notices) {
		this.scholarships = scholarships;
		this.notices = notices;
	}

	@Override
	@GetMapping("/scholarships/{scholarshipId}")
	public ResponseEntity<ApiResponse<ScholarshipDetailResponse>> getScholarship(
			@PathVariable String scholarshipId, HttpServletRequest request) {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.of(
				scholarships.findDetail(scholarshipId), RequestIdFilter.getRequestId(request)));
	}
	@Override
	@GetMapping("/scholarship-notices")
	public ResponseEntity<ApiResponse<ScholarshipNoticeListResponse>> getScholarshipNotices(
			@RequestParam ScholarshipNoticeType noticeType,
			@RequestParam(defaultValue = "0") int page,
			@RequestParam(defaultValue = "20") int size,
			@AuthenticationPrincipal String userId, HttpServletRequest request) {
		long accountId;
		try {
			accountId = Long.parseLong(userId);
		} catch (NumberFormatException invalidId) {
			throw new BusinessException(ErrorCode.TOKEN_INVALID);
		}
		if (accountId <= 0) {
			throw new BusinessException(ErrorCode.TOKEN_INVALID);
		}
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.of(
				notices.findNotices(accountId, noticeType, page, size), RequestIdFilter.getRequestId(request)));
	}
}
