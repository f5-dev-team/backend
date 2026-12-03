package com.f5.scholarship_backend.domain.scholarship.controller;

import com.f5.scholarship_backend.domain.scholarship.controller.docs.ScholarshipControllerDocs;
import com.f5.scholarship_backend.domain.scholarship.dto.ScholarshipDetailResponse;
import com.f5.scholarship_backend.domain.scholarship.service.ScholarshipDetailService;
import com.f5.scholarship_backend.global.config.RequestIdFilter;
import com.f5.scholarship_backend.global.response.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/scholarships")
public class ScholarshipController implements ScholarshipControllerDocs {
	private final ScholarshipDetailService scholarships;

	public ScholarshipController(ScholarshipDetailService scholarships) {
		this.scholarships = scholarships;
	}

	@Override
	@GetMapping("/{scholarshipId}")
	public ResponseEntity<ApiResponse<ScholarshipDetailResponse>> getScholarship(
			@PathVariable String scholarshipId, HttpServletRequest request) {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.of(
				scholarships.findDetail(scholarshipId), RequestIdFilter.getRequestId(request)));
	}
}
