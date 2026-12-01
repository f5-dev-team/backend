package com.f5.scholarship_backend.domain.scholarship.controller;

import java.security.Principal;
import com.f5.scholarship_backend.domain.document.dto.DocumentAccessResponse;
import com.f5.scholarship_backend.domain.document.service.DocumentAccessService;
import com.f5.scholarship_backend.domain.scholarship.controller.docs.AdminScholarshipControllerDocs;
import com.f5.scholarship_backend.domain.scholarship.dto.AdminScholarshipDetailResponse;
import com.f5.scholarship_backend.domain.scholarship.dto.AdminScholarshipListResponse;
import com.f5.scholarship_backend.domain.scholarship.dto.AdminScholarshipUpdateRequest;
import com.f5.scholarship_backend.domain.scholarship.service.AdminScholarshipService;
import com.f5.scholarship_backend.global.config.RequestIdFilter;
import com.f5.scholarship_backend.global.exception.BusinessException;
import com.f5.scholarship_backend.global.exception.ErrorCode;
import com.f5.scholarship_backend.global.response.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/scholarships")
public class AdminScholarshipController implements AdminScholarshipControllerDocs {
	private final AdminScholarshipService scholarships;
	private final DocumentAccessService documents;

	public AdminScholarshipController(AdminScholarshipService scholarships, DocumentAccessService documents) {
		this.scholarships = scholarships;
		this.documents = documents;
	}

	@Override
	@GetMapping
	public ResponseEntity<ApiResponse<AdminScholarshipListResponse>> getScholarships(
			@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size,
			@RequestParam(defaultValue = "") String keyword, @RequestParam(required = false) String processingStatus,
			HttpServletRequest request) {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.of(
				scholarships.findList(page, size, keyword, processingStatus), RequestIdFilter.getRequestId(request)));
	}

	@Override
	@GetMapping("/{scholarshipId}")
	public ResponseEntity<ApiResponse<AdminScholarshipDetailResponse>> getScholarship(
			@PathVariable String scholarshipId, HttpServletRequest request) {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.of(
				scholarships.findDetail(scholarshipId), RequestIdFilter.getRequestId(request)));
	}

	@Override
	@PatchMapping("/{scholarshipId}")
	public ResponseEntity<ApiResponse<AdminScholarshipDetailResponse>> updateScholarship(
			@PathVariable String scholarshipId, @RequestBody AdminScholarshipUpdateRequest patch,
			Principal principal, HttpServletRequest request) {
		long editor;
		try {
			editor = principal == null ? 0 : Long.parseLong(principal.getName());
		} catch (NumberFormatException invalidPrincipal) {
			throw new BusinessException(ErrorCode.TOKEN_INVALID);
		}
		if (editor <= 0) {
			throw new BusinessException(ErrorCode.TOKEN_INVALID);
		}
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.of(
				scholarships.update(scholarshipId, patch, editor), RequestIdFilter.getRequestId(request)));
	}

	@Override
	@GetMapping("/{scholarshipId}/documents/{documentId}")
	public ResponseEntity<ApiResponse<DocumentAccessResponse>> getScholarshipDocument(
			@PathVariable String scholarshipId, @PathVariable String documentId, HttpServletRequest request) {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.of(
				documents.findAccess(scholarshipId, documentId), RequestIdFilter.getRequestId(request)));
	}
}
